package sk.viktor.scope;

import java.nio.ByteBuffer;
import java.util.Arrays;

public final class Yuv420Test {
    public static void main(String[] args) {
        Yuv420 image = new Yuv420(4, 2);
        // Padded luma and interleaved chroma. V starts one byte into the same allocation.
        ByteBuffer y = ByteBuffer.wrap(new byte[]{16, (byte)235, 81, 81, 0, 0,
                (byte)235, 16, 81, 81});
        ByteBuffer uv = ByteBuffer.wrap(new byte[]{(byte)128, (byte)128, 90, (byte)240});
        image.plane(0, y, 6, 1);
        image.plane(1, uv, 4, 2);
        uv.position(1);
        image.plane(2, uv, 4, 2);
        int white = 0xffffffff, black = 0xff000000, red = 0xffff0000;
        int[] expected = {black, white, red, red, white, black, red, red};
        if (!Arrays.equals(expected, image.rgb())) throw new AssertionError(Arrays.toString(image.rgb()));
        if (uv.position() != 1 || y.position() != 0) throw new AssertionError("Buffer position changed");
        System.out.println("Padded and interleaved Camera2 frame passed");
    }
}
