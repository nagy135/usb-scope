package sk.viktor.scope;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.hardware.usb.*;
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
            } else if (camera() == null) {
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
        connect();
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

    private UsbDevice camera() {
        if (usb != null) for (UsbDevice d : usb.getDeviceList().values())
            if (d.getVendorId() == 0x349c && d.getProductId() == 0x0411) return d;
        return null;
    }

    private void explain(String title, String detail, String action) {
        ui.message(title, detail, action, this::connect);
    }

    private void connect() {
        if (!started || probe != null || askingCamera || askingUsb) return;
        UsbDevice d = camera();
        if (d == null) {
            explain("Connect your camera", "Plug the USB probe into your phone.\nUse a USB OTG adapter if needed.", "Check connection");
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            explain("Camera access", "Android requires camera permission for USB video.", null);
            askingCamera = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
            return;
        }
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
        else if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA))
            explain("Allow camera access", "Android requires camera permission for USB video.", "Try again");
        else ui.message("Camera access is off", "Allow camera access in Scope’s app settings.", "Open settings",
                () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))));
    }

    private void disconnect() {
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
