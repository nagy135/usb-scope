package sk.viktor.scope;

import android.annotation.SuppressLint;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.util.Size;
import java.util.Arrays;
import java.util.Collections;

// Some phones publish a USB camera through Camera2. Never substitute a phone lens.
final class ExternalCamera extends CameraDevice.StateCallback {
    static String find(CameraManager manager) throws CameraAccessException {
        if (manager == null) return null;
        for (String id : manager.getCameraIdList()) {
            CameraCharacteristics caps = manager.getCameraCharacteristics(id);
            if (!Integer.valueOf(CameraCharacteristics.LENS_FACING_EXTERNAL)
                    .equals(caps.get(CameraCharacteristics.LENS_FACING))) continue;
            StreamConfigurationMap map = caps.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes = map == null ? null : map.getOutputSizes(ImageFormat.YUV_420_888);
            if (sizes != null && Arrays.asList(sizes).contains(new Size(Probe.WIDTH, Probe.HEIGHT)))
                return id;
        }
        return null;
    }

    private final MainActivity screen;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Yuv420 decoder = new Yuv420(Probe.WIDTH, Probe.HEIGHT);
    private final Runnable timeout = () -> fail("No frames from Android’s external camera");
    private ImageReader reader;
    private CameraDevice camera;
    private boolean closed;

    ExternalCamera(MainActivity screen) { this.screen = screen; }

    @SuppressLint("MissingPermission") // MainActivity checks CAMERA before searching Camera2.
    void open(CameraManager manager, String id) {
        try {
            reader = ImageReader.newInstance(Probe.WIDTH, Probe.HEIGHT, ImageFormat.YUV_420_888, 3);
            reader.setOnImageAvailableListener(this::read, main);
            main.postDelayed(timeout, 6000);
            manager.openCamera(id, this, main);
        } catch (CameraAccessException | RuntimeException e) {
            fail("Android could not open the external camera");
        }
    }

    private void read(ImageReader source) {
        if (closed) return;
        try (Image image = source.acquireLatestImage()) {
            if (image == null) return;
            Image.Plane[] p = image.getPlanes();
            for (int i = 0; i < 3; i++)
                decoder.plane(i, p[i].getBuffer(), p[i].getRowStride(), p[i].getPixelStride());
            screen.frame(decoder.rgb());
            main.removeCallbacks(timeout);
            main.postDelayed(timeout, 6000);
        } catch (RuntimeException e) {
            fail("Could not read the external camera image");
        }
    }

    @Override public void onOpened(CameraDevice device) {
        if (closed) { device.close(); return; }
        camera = device;
        try {
            CaptureRequest.Builder request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            request.addTarget(reader.getSurface());
            camera.createCaptureSession(Collections.singletonList(reader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession session) {
                    if (closed) { session.close(); return; }
                    try {
                        session.setRepeatingRequest(request.build(), null, main);
                    } catch (CameraAccessException | RuntimeException e) {
                        fail("External camera preview failed");
                    }
                }
                @Override public void onConfigureFailed(CameraCaptureSession session) {
                    fail("External camera rejected preview mode");
                }
            }, main);
        } catch (CameraAccessException | RuntimeException e) {
            fail("Could not configure the external camera");
        }
    }

    @Override public void onDisconnected(CameraDevice device) {
        device.close();
        fail("External camera disconnected");
    }

    @Override public void onError(CameraDevice device, int error) {
        device.close();
        fail("External camera error " + error);
    }

    private void fail(String reason) {
        if (!closed) screen.failed(reason);
    }

    void close() {
        closed = true;
        main.removeCallbacks(timeout);
        if (camera != null) camera.close();
        if (reader != null) reader.close();
    }
}
