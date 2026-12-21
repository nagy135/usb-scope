#pragma once
#include <stdbool.h>
#include <stdint.h>
#include <string.h>

enum { WIDTH = 640, HEIGHT = 480, PIXELS = WIDTH * HEIGHT, FRAME_BYTES = PIXELS * 2 };

typedef struct {
    uint8_t bytes[FRAME_BYTES];
    size_t used;
    int fid;
    bool damaged;
} Frame;

static inline unsigned clip(int x) {
    return x < 0 ? 0u : x > 255 ? 255u : (unsigned)x;
}

// BT.601 limited-range YUY2. Adjacent pixels share chroma.
static void decode(const uint8_t *src, uint32_t *dst) {
    for (int i = 0; i < PIXELS; i += 2, src += 4) {
        int u = src[1] - 128, v = src[3] - 128;
        int r = 409*v, g = -100*u - 208*v, b = 516*u;
        for (int j = 0; j < 2; ++j) {
            int y = 298 * (src[j*2] - 16) + 128;
            dst[i+j] = 0xff000000u | (clip((y+r)>>8)<<16) |
                       (clip((y+g)>>8)<<8) | clip((y+b)>>8);
        }
    }
}

// One isochronous packet per microframe. Never join fragments across frames.
// Some cameras omit EOF, so publish as soon as the exact fixed size arrives.
static bool consume(Frame *f, const uint8_t *p, size_t n) {
    if (n < 2 || p[0] < 2 || p[0] > n) {
        f->damaged = true;
        return false;
    }
    int fid = p[1] & 1;
    if (f->fid != fid) {
        f->fid = fid;
        f->used = 0;
        f->damaged = false;
    }
    size_t len = n - p[0];
    if ((p[1] & 0x40) || len > FRAME_BYTES - f->used) f->damaged = true;
    if (!f->damaged) {
        memcpy(f->bytes + f->used, p + p[0], len);
        f->used += len;
    }
    bool ready = !f->damaged && f->used == FRAME_BYTES;
    if (ready) f->damaged = true; // Ignore trailing payload until FID or EOF.
    if (p[1] & 2) f->fid = -1;
    return ready;
}
