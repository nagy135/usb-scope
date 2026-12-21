package sk.viktor.scope;

import android.hardware.usb.*;
import android.system.Os;
import java.io.IOException;
import java.nio.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class Probe implements Runnable {
    static { System.loadLibrary("scope"); }
    static final int WIDTH = 640, HEIGHT = 480;
    private final UsbManager manager;
    private final UsbDevice device;
    private final MainActivity screen;
    private final ByteBuffer output = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4)
            .order(ByteOrder.nativeOrder());
    private final IntBuffer colors = output.asIntBuffer();
    private final int[] pending = new int[WIDTH * HEIGHT];
    private final AtomicBoolean posted = new AtomicBoolean();
    volatile boolean stopped;

    Probe(UsbManager manager, UsbDevice device, MainActivity screen) {
        this.manager = manager;
        this.device = device;
        this.screen = screen;
    }

    private native int stream(int fd, ByteBuffer output);

    // Called on the USB thread. Skip preview updates if the UI is still drawing.
    private boolean tick(boolean ready) {
        if (stopped) return false;
        if (ready && posted.compareAndSet(false, true)) {
            colors.rewind();
            colors.get(pending);
            screen.runOnUiThread(() -> {
                if (!stopped) screen.frame(pending);
                posted.set(false);
            });
        }
        return true;
    }

    private UsbInterface find(int id, int alt) throws IOException {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface face = device.getInterface(i);
            if (face.getId() == id && face.getAlternateSetting() == alt &&
                    face.getInterfaceClass() == UsbConstants.USB_CLASS_VIDEO) return face;
        }
        throw new IOException("Missing video interface " + id + "/" + alt);
    }

    private void control(UsbDeviceConnection c, boolean read, int selector, byte[] data)
            throws IOException {
        int n = c.controlTransfer(read ? 0xa1 : 0x21, read ? 0x81 : 1,
                selector << 8, 1, data, data.length, 1200);
        if (n != data.length) throw new IOException("UVC " +
                (selector == 2 ? "commit" : read ? "probe read" : "probe") + " failed (" + n + ")");
    }

    private void negotiate(UsbDeviceConnection c) throws IOException {
        // UVC 1.0, format 1 (YUY2), frame 1 (640 x 480), interval in 100 ns units.
        ByteBuffer b = ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short)1).put((byte)1).put((byte)1).putInt(333333);
        control(c, false, 1, b.array());
        control(c, true, 1, b.array());
        if (b.get(2) != 1 || b.get(3) != 1 || b.getInt(22) > 3072)
            throw new IOException("Camera rejected the 640 × 480 video mode");
        control(c, false, 2, b.array());
    }

    private void capture(UsbDeviceConnection c) throws IOException {
        UsbInterface control = find(0, 0), idle = find(1, 0), active = find(1, 1);
        if (active.getEndpointCount() != 1 || active.getEndpoint(0).getAddress() != 0x81 ||
                active.getEndpoint(0).getType() != UsbConstants.USB_ENDPOINT_XFER_ISOC)
            throw new IOException("Unexpected video endpoint");
        if (!c.claimInterface(control, true)) throw new IOException("USB camera control is busy");
        try {
            if (!c.claimInterface(idle, true)) throw new IOException("USB video interface is busy");
            try {
                negotiate(c);
                if (stopped) return;
                if (!c.setInterface(active)) throw new IOException("USB video bandwidth unavailable");
                try {
                    int error = stream(c.getFileDescriptor(), output);
                    if (error != 0) throw new IOException("USB video · " + Os.strerror(error));
                } finally {
                    c.setInterface(idle);
                }
            } finally {
                c.releaseInterface(idle);
            }
        } finally {
            c.releaseInterface(control);
        }
    }

    @Override public void run() {
        if (stopped) return;
        try {
            UsbDeviceConnection c = manager.openDevice(device);
            if (c == null) throw new IOException("Android could not open the camera");
            try { capture(c); } finally { c.close(); }
        } catch (IOException | RuntimeException e) {
            screen.runOnUiThread(() -> {
                if (!stopped) screen.failed(e.getMessage());
            });
        }
    }
}
