package sk.viktor.scope;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.hardware.usb.*;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraManager;
import java.util.Collection;
import java.util.Locale;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.*;
import android.widget.Toast;
import java.io.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final String USB_RESULT = "sk.viktor.scope.USB_RESULT";
    private static final ExecutorService CAMERA = Executors.newSingleThreadExecutor();
    private UsbManager usb;
    private Viewer ui;
    private Probe probe;
    private ExternalCamera external;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable nextCheck = this::checkDevices;
    private long scanEnd;
    private boolean requestedCamera;
    private boolean scanning;
    private boolean started, askingCamera, askingUsb, live, frozen, mirror;
    private int rotation;
    private final Bitmap image = Bitmap.createBitmap(Probe.WIDTH, Probe.HEIGHT, Bitmap.Config.ARGB_8888);

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (USB_RESULT.equals(intent.getAction())) {
                askingUsb = false;
                UsbDevice d = camera();
                if (d != null && !usb.hasPermission(d)) {
                    explain("USB access needed", "Allow Scope to open the HD camera.", "Try again");
                    return;
                }
            } else {
                if (external != null || camera() != null) return;
                askingUsb = false;
                disconnect();
            }
            connect();
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        usb = getSystemService(UsbManager.class);
        ui = new Viewer(this, image);
        setContentView(ui);
        IntentFilter filter = new IntentFilter(USB_RESULT);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        // Attach is handled by the manifest. Requesting access here too opens two dialogs.
        // Earlier Android versions enforce a signature permission instead.
        int flags = Build.VERSION.SDK_INT >= 33 ? RECEIVER_NOT_EXPORTED : 0;
        registerReceiver(receiver, filter, "sk.viktor.scope.INTERNAL", null, flags);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        ui.arrange(c.orientation == Configuration.ORIENTATION_LANDSCAPE);
    }

    @Override public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        connect();
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        if (requestedCamera && !askingCamera && !hasCameraPermission()) permissionDenied();
        else connect();
    }

    @Override protected void onStop() {
        started = false;
        disconnect();
        super.onStop();
    }

    @Override protected void onDestroy() {
        unregisterReceiver(receiver);
        super.onDestroy();
    }

    private Collection<UsbDevice> devices() {
        return usb == null ? java.util.Collections.emptyList() : usb.getDeviceList().values();
    }

    private UsbDevice camera() {
        for (UsbDevice d : devices())
            if (d.getVendorId() == 0x349c && d.getProductId() == 0x0411) return d;
        return null;
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void explain(String title, String detail, String action) {
        ui.message(title, detail, action, this::connect);
    }

    private void connect() {
        if (!started || probe != null || external != null || askingCamera || askingUsb) return;
        stopScan();
        if (!hasCameraPermission()) {
            explain("Camera access", "Android requires camera permission for USB video.", null);
            requestedCamera = askingCamera = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
            return;
        }
        scanEnd = SystemClock.elapsedRealtime() + 5000;
        scanning = true;
        checkDevices();
    }

    private void stopScan() {
        scanning = false;
        main.removeCallbacks(nextCheck);
    }

    private void checkDevices() {
        if (!started || !scanning) return;
        UsbDevice d = camera();
        if (d != null) {
            stopScan();
            openUsb(d);
            return;
        }

        CameraManager service = getSystemService(CameraManager.class);
        boolean cameraServiceError = false;
        try {
            String id = ExternalCamera.find(service);
            if (id != null) {
                stopScan();
                explain("Starting camera", "Android external camera  ·  640 × 480", null);
                external = new ExternalCamera(this);
                external.open(service, id);
                return;
            }
        } catch (CameraAccessException | RuntimeException e) {
            cameraServiceError = true;
        }

        long left = scanEnd - SystemClock.elapsedRealtime();
        if (left > 0) {
            explain("Checking connection", "Looking for USB video and external cameras…\n"
                    + ((left + 999) / 1000) + " seconds left", null);
            main.postDelayed(nextCheck, Math.min(500, left));
            return;
        }
        stopScan();
        showReport(cameraServiceError);
    }

    private void showReport(boolean cameraServiceError) {
        boolean host = getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST);
        Collection<UsbDevice> connected = devices();
        String title, advice;
        if (connected.isEmpty()) {
            title = host ? "No USB devices detected" : "USB host unavailable";
            advice = host ? "Unlock the phone and reconnect the probe. Test the adapter with a wired mouse or try a different USB data adapter."
                    : "Android does not report USB host support on this device.";
        } else {
            title = "Probe not found";
            StringBuilder list = new StringBuilder("Expected 349c:0411. Android sees");
            for (UsbDevice device : connected) {
                boolean video = device.getDeviceClass() == UsbConstants.USB_CLASS_VIDEO;
                for (int i = 0; i < device.getInterfaceCount(); i++)
                    video |= device.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_VIDEO;
                list.append(String.format(Locale.ROOT, "\n%04x:%04x  ·  %s",
                        device.getVendorId(), device.getProductId(), video ? "USB video" : "USB device"));
            }
            advice = list.toString();
        }
        String report = Build.MODEL + "  ·  Android " + Build.VERSION.RELEASE +
                "\nUSB host " + (host ? "supported" : "unavailable") + "  ·  Camera allowed" +
                "\n" + (cameraServiceError ? "Camera service unavailable" : "No external 640 × 480 camera");
        explain(title, advice + "\n\n" + report, "Scan again");
    }

    private void openUsb(UsbDevice d) {
        if (!usb.hasPermission(d)) {
            explain("Allow USB access", "Confirm the request to open the HD camera.", null);
            askingUsb = true;
            // Trust UsbManager.hasPermission, never extras supplied by a broadcast.
            Intent result = new Intent(USB_RESULT).setPackage(getPackageName());
            try {
                usb.requestPermission(d, PendingIntent.getBroadcast(this, 0, result,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            } catch (RuntimeException e) {
                askingUsb = false;
                failed(e.getMessage());
            }
            return;
        }
        explain("Starting camera", "HD camera  ·  640 × 480", null);
        probe = new Probe(usb, d, this);
        CAMERA.execute(probe);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        askingCamera = false;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) connect();
        else permissionDenied();
    }

    private void permissionDenied() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA))
            explain("Allow camera access", "Android requires camera permission for USB video.", "Try again");
        else ui.message("Camera access is off", "Allow camera access in Scope’s app settings.", "Open settings",
                () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))));
    }

    private void disconnect() {
        stopScan();
        if (external != null) external.close();
        external = null;
        if (probe != null) probe.stopped = true;
        probe = null;
        live = frozen = false;
        ui.setKeepScreenOn(false);
    }

    void failed(String reason) {
        disconnect();
        explain("Can’t start camera", reason + ".\nUnplug the probe and reconnect it.", "Try again");
    }

    void frame(int[] argb) {
        if (frozen) return;
        image.setPixels(argb, 0, image.getWidth(), 0, 0, image.getWidth(), image.getHeight());
        if (!live) {
            live = true;
            ui.setKeepScreenOn(true);
            refresh();
        }
        ui.redraw();
    }

    private void refresh() { ui.showFrame(frozen, mirror, rotation); }

    void rotate() { rotation = (rotation + 90) % 360; refresh(); }
    void flip() { mirror = !mirror; refresh(); }
    void freeze() { frozen = !frozen; refresh(); }

    void save() {
        if (!live) return;
        Matrix m = new Matrix();
        m.setRotate(rotation);
        if (mirror) m.postScale(-1, 1);
        Bitmap photo = Bitmap.createBitmap(image, 0, 0, image.getWidth(), image.getHeight(), m, false);
        if (photo == image) photo = image.copy(Bitmap.Config.ARGB_8888, false);
        Bitmap snapshot = photo;
        ui.saving(true);
        new Thread(() -> {
            String result;
            try {
                writePhoto(snapshot);
                result = "Saved to Pictures/Scope";
            } catch (IOException | RuntimeException e) {
                result = "Photo could not be saved";
            }
            String message = result;
            runOnUiThread(() -> {
                ui.saving(false);
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            });
        }, "Save photo").start();
    }

    private void writePhoto(Bitmap photo) throws IOException {
        ContentResolver store = getContentResolver();
        ContentValues meta = new ContentValues();
        meta.put(MediaStore.Images.Media.DISPLAY_NAME, "Scope_" + System.currentTimeMillis() + ".png");
        meta.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        meta.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Scope");
        meta.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = store.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, meta);
        if (uri == null) throw new IOException();
        try {
            try (OutputStream out = store.openOutputStream(uri)) {
                if (out == null || !photo.compress(Bitmap.CompressFormat.PNG, 100, out))
                    throw new IOException();
            }
            meta.clear();
            meta.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (store.update(uri, meta, null, null) != 1) throw new IOException();
        } catch (IOException | RuntimeException e) {
            store.delete(uri, null, null);
            throw e;
        }
    }
}
