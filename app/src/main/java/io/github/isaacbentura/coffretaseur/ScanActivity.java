package io.github.isaacbentura.coffretaseur;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.view.LifecycleCameraController;
import androidx.camera.view.PreviewView;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Appareil photo du coffre : les photos restent en mémoire et n'apparaissent jamais dans la galerie. */
public class ScanActivity extends ComponentActivity {
    private static volatile long used;
    private static volatile boolean front;
    /** Appelé si l'utilisateur quitte l'application depuis l'appareil photo. */
    static Runnable onLeave;

    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private LifecycleCameraController camera;
    private TextView done, light;
    private View shutter;
    private boolean busy;

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { finish(); }
    };

    /** Millisecondes depuis le dernier geste, ou -1 si l'appareil photo n'est pas à l'écran. */
    static long idle() { return front ? SystemClock.elapsedRealtime() - used : -1; }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(int label, View.OnClickListener act) {
        TextView t = new TextView(this);
        if (label != 0) t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(17);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(56));
        t.setOnClickListener(act);
        return t;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        getWindow().getDecorView().setSystemUiVisibility(0);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        LinearLayout top = new LinearLayout(this);
        TextView cancel = text(R.string.scan_cancel, v -> finish());
        light = text(R.string.scan_light, v -> {
            boolean on = !v.isSelected();
            v.setSelected(on);
            ((TextView) v).setTextColor(on ? 0xffffd54a : Color.WHITE);
            camera.enableTorch(on);
        });
        top.addView(cancel, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(light, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top);
        PreviewView preview = new PreviewView(this);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        root.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView hint = text(R.string.scan_hint, null);
        hint.setTextSize(14);
        hint.setMinHeight(dp(36));
        root.addView(hint);
        FrameLayout bottom = new FrameLayout(this);
        shutter = new View(this);
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.OVAL);
        round.setColor(Color.WHITE);
        round.setStroke(dp(5), 0xff1F5FE0);
        shutter.setBackground(round);
        shutter.setContentDescription(getString(R.string.scan_shoot));
        shutter.setOnClickListener(v -> shoot());
        bottom.addView(shutter, new FrameLayout.LayoutParams(dp(76), dp(76), Gravity.CENTER));
        done = text(0, v -> { setResult(RESULT_OK, new Intent()); finish(); });
        done.setPadding(dp(18), 0, dp(18), 0);
        bottom.addView(done, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
        root.addView(bottom, new LinearLayout.LayoutParams(-1, dp(108)));
        setContentView(root);
        count();
        camera = new LifecycleCameraController(this);
        camera.setEnabledUseCases(LifecycleCameraController.IMAGE_CAPTURE);
        camera.setImageCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY);
        preview.setController(camera);
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera.bindToLifecycle(this);
        else requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        super.onRequestPermissionsResult(request, names, results);
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            camera.bindToLifecycle(this);
        } else {
            Toast.makeText(this, R.string.scan_denied, Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void count() {
        int n = Scan.copy().size();
        done.setVisibility(n == 0 ? View.INVISIBLE : View.VISIBLE);
        done.setText(getString(R.string.scan_done, n));
    }

    private void shoot() {
        if (busy) return;
        busy = true;
        shutter.setAlpha(.35f);
        try {
            camera.takePicture(work, new ImageCapture.OnImageCapturedCallback() {
                @Override
                public void onCaptureSuccess(ImageProxy image) {
                    boolean good = true;
                    try {
                        ByteBuffer b = image.getPlanes()[0].getBuffer();
                        byte[] jpeg = new byte[b.remaining()];
                        b.get(jpeg);
                        Scan.add(Scan.of(jpeg, image.getImageInfo().getRotationDegrees()));
                    } catch (RuntimeException | OutOfMemoryError e) {
                        good = false;
                    } finally {
                        image.close();
                    }
                    ready(good);
                }

                @Override public void onError(ImageCaptureException e) { ready(false); }
            });
        } catch (IllegalStateException e) { // appareil photo pas encore prêt
            ready(false);
        }
    }

    private void ready(boolean good) {
        runOnUiThread(() -> {
            busy = false;
            shutter.setAlpha(1);
            count();
            if (!good) Toast.makeText(this, R.string.scan_failed, Toast.LENGTH_SHORT).show();
        });
    }

    @Override public void onUserInteraction() { super.onUserInteraction(); used = SystemClock.elapsedRealtime(); }

    @Override protected void onStart() { super.onStart(); front = true; used = SystemClock.elapsedRealtime(); }

    @Override
    protected void onStop() {
        super.onStop();
        front = false;
        if (!isFinishing()) {
            finish();
            if (onLeave != null) onLeave.run();
        }
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(screenOff);
        work.shutdown();
        super.onDestroy();
    }
}
