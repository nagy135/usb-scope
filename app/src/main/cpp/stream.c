#include "yuy2.h"
#include <errno.h>
#include <jni.h>
#include <linux/usbdevice_fs.h>
#include <poll.h>
#include <stdlib.h>
#include <sys/ioctl.h>
#include <time.h>

// Endpoint 0x81, wMaxPacketSize 0x1400 = three 1024-byte transactions.
// Eight requests keep 32 ms of video queued while converting a completed frame.
enum { PACKET = 3072, COUNT = 32, DEPTH = 8 };

static long long millis(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000;
}

static int submit(int fd, struct usbdevfs_urb *u) {
    u->type = USBDEVFS_URB_TYPE_ISO;
    u->endpoint = 0x81;
    u->flags = USBDEVFS_URB_ISO_ASAP;
    u->buffer_length = PACKET * COUNT;
    u->number_of_packets = COUNT;
    for (int i = 0; i < COUNT; i++) u->iso_frame_desc[i].length = PACKET;
    return ioctl(fd, USBDEVFS_SUBMITURB, u);
}

JNIEXPORT jint JNICALL Java_sk_viktor_scope_Probe_stream(
        JNIEnv *env, jobject self, jint fd, jobject pixels) {
    uint32_t *out = (*env)->GetDirectBufferAddress(env, pixels);
    if (!out || (*env)->GetDirectBufferCapacity(env, pixels) < PIXELS*4) return EINVAL;
    jclass cls = (*env)->GetObjectClass(env, self);
    jmethodID tick = (*env)->GetMethodID(env, cls, "tick", "(Z)Z");
    if (!tick) return EINVAL;
    struct usbdevfs_urb *queue[DEPTH] = {0};
    Frame *f = calloc(1, sizeof(Frame));
    if (!f) return ENOMEM;
    f->fid = -1;
    int error = 0;
    for (int i = 0; i < DEPTH; i++) {
        struct usbdevfs_urb *u = calloc(1, sizeof(*u) + COUNT*sizeof(*u->iso_frame_desc));
        queue[i] = u;
        if (!u || !(u->buffer = malloc(PACKET * COUNT))) { error = ENOMEM; goto done; }
        if (submit(fd, u) < 0) { error = errno; goto done; }
    }

    long long lastFrame = millis();
    struct pollfd poller = { .fd = fd, .events = POLLOUT };
    for (;;) {
        bool ready = false;
        int result = poll(&poller, 1, 100);
        if (result < 0 && errno != EINTR) { error = errno; break; }
        if (result > 0) {
            struct usbdevfs_urb *u = NULL;
            if (ioctl(fd, USBDEVFS_REAPURBNDELAY, &u) < 0) {
                if (errno == EINTR || errno == EAGAIN) {
                    if (poller.revents & (POLLERR | POLLHUP)) { error = ENODEV; break; }
                } else { error = errno; break; }
            } else {
                if (u->status < 0) { error = -u->status; break; }
                for (int i = 0; i < COUNT; i++) {
                    struct usbdevfs_iso_packet_desc p = u->iso_frame_desc[i];
                    if (p.status || p.actual_length > PACKET) { f->damaged = true; continue; }
                    if (p.actual_length && consume(f, (uint8_t*)u->buffer + i*PACKET, p.actual_length)) {
                        decode(f->bytes, out);
                        ready = true;
                        lastFrame = millis();
                    }
                }
                if (submit(fd, u) < 0) { error = errno; break; }
            }
        }
        jboolean keep = (*env)->CallBooleanMethod(env, self, tick, (jboolean)ready);
        if ((*env)->ExceptionCheck(env) || !keep) break;
        if (millis() - lastFrame > 4000) { error = ETIMEDOUT; break; }
    }
done:
    for (int i = 0; i < DEPTH; i++)
        if (queue[i]) ioctl(fd, USBDEVFS_DISCARDURB, queue[i]);
    void *completed;
    while (ioctl(fd, USBDEVFS_REAPURBNDELAY, &completed) == 0) {}
    for (int i = 0; i < DEPTH; i++) {
        if (queue[i]) { free(queue[i]->buffer); free(queue[i]); }
    }
    free(f);
    return error;
}
