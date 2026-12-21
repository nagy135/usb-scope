#include "../app/src/main/cpp/yuy2.h"
#include <assert.h>
#include <stdio.h>

static Frame frame = {.fid = -1};
static uint32_t pixels[PIXELS];

// 256 packets with a UVC header, PTS and SCR, alternating black and white.
static bool feed(int fid, int dropped, int corrupt, bool eof) {
    uint8_t packet[2412] = {12};
    for (int i = 12; i < 2412; i += 4) {
        packet[i] = 16;
        packet[i+1] = packet[i+3] = 128;
        packet[i+2] = 235;
    }
    bool published = false;
    for (int i = 0; i < 256; i++) {
        if (i == dropped) continue;
        packet[1] = 0x8c | fid | (eof && i == 255 ? 2 : 0) | (i == corrupt ? 64 : 0);
        if (consume(&frame, packet, sizeof(packet))) {
            assert(i == 255 && !published);
            published = true;
        }
    }
    return published;
}

int main(void) {
    assert(feed(0, -1, -1, true));
    decode(frame.bytes, pixels);
    for (int i = 0; i < PIXELS; ++i)
        assert(pixels[i] == (i % 2 ? 0xffffffffu : 0xff000000u));
    assert(!feed(1, 140, -1, true));
    assert(!feed(0, -1, 5, true));
    assert(feed(1, -1, -1, false));
    assert(feed(0, -1, -1, true));
    assert(!consume(&frame, (uint8_t[]){12,1}, 2));
    assert(!consume(&frame, (uint8_t[]){1,2}, 2));
    assert(feed(1, -1, -1, true));
    puts("UVC assembly, dropped packets, resynchronization and YUY2 conversion passed");
}
