package sk.viktor.scope;

import java.nio.ByteBuffer;

// Copy only visible samples. Android can expose padded rows and overlapping U/V planes.
final class Yuv420 {
    private final int width, height;
    private final byte[][] planes;
    private final int[] pixels;

    Yuv420(int width, int height) {
        this.width = width;
        this.height = height;
        int n = width * height;
        pixels = new int[n];
        planes = new byte[][]{new byte[n], new byte[n/4], new byte[n/4]};
    }

    void plane(int index, ByteBuffer buffer, int rowStride, int pixelStride) {
        int start = buffer.position();
        int w = index == 0 ? width : width/2;
        int h = index == 0 ? height : height/2;
        byte[] out = planes[index];
        for (int row = 0; row < h; row++) {
            int offset = start + row * rowStride;
            if (pixelStride == 1) {
                buffer.position(offset);
                buffer.get(out, row*w, w);
            } else {
                for (int x = 0; x < w; x++)
                    out[row*w+x] = buffer.get(offset + x*pixelStride);
            }
        }
        buffer.position(start);
    }

    private static int clip(int v) { return Math.min(255, Math.max(0, v >> 8)); }

    int[] rgb() {
        for (int row = 0; row < height; row++) {
            for (int x = 0; x < width; x++) {
                int i = row*width + x, uv = (row/2)*(width/2) + x/2;
                int y = ((planes[0][i] & 255) - 16)*298 + 128;
                int u = (planes[1][uv] & 255) - 128, v = (planes[2][uv] & 255) - 128;
                pixels[i] = 0xff000000 | clip(y + 409*v) << 16 |
                        clip(y - 100*u - 208*v) << 8 | clip(y + 516*u);
            }
        }
        return pixels;
    }
}
