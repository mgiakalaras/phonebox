package net.oxog.phonebox.lite;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Camera;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Scans the pairing QR code from the computer's settings page with the tablet's camera (old Camera API, which
 * Android 4.4 has) and ZXing. Returns the link in the result Intent's "link" extra; only PhoneBox pairing links are
 * accepted, anything else keeps scanning.
 */
public final class ScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {
    static final String EXTRA_LINK = "link";
    private static final int PERMISSION = 7;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final QRCodeReader reader = new QRCodeReader();
    private final Map<DecodeHintType, Object> hints = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
    private HandlerThread decodeThread;
    private Handler decoder;
    private Camera camera;
    private SurfaceHolder holder;
    private boolean surfaceReady, decoding, done;
    private int previewW, previewH;
    private TextView hint;
    private int frames;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        SurfaceView preview = new SurfaceView(this);
        root.addView(preview, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        holder = preview.getHolder();
        holder.addCallback(this);
        holder.setType(SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS); // needed before Android 3.0, harmless after

        View frame = new View(this) {
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            { p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(Views.dpRaw(getContext(), 3)); p.setColor(0xCCFFFFFF); }
            @Override protected void onDraw(android.graphics.Canvas c) {
                float s = Math.min(getWidth(), getHeight()) * 0.62f, cx = getWidth() / 2f, cy = getHeight() / 2f;
                c.drawRect(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2, p);
            }
        };
        root.addView(frame, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Views.dpRaw(this, 16);
        bar.setPadding(pad, pad, pad, pad);
        bar.setBackgroundColor(0xAA000000);
        hint = new TextView(this);
        hint.setTextColor(0xFFFFFFFF);
        hint.setTextSize(16);
        hint.setGravity(Gravity.CENTER);
        hint.setText("Point the camera at the right-hand QR code on the computer (\"Scan this with the phone's camera\").");
        bar.addView(hint);
        Button cancel = new Button(this);
        cancel.setText("Cancel");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cl.topMargin = Views.dpRaw(this, 8);
        bar.addView(cancel, cl);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(bar, bl);

        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        decodeThread = new HandlerThread("qr-decode");
        decodeThread.start();
        decoder = new Handler(decodeThread.getLooper());
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.CAMERA }, PERMISSION);
            return;
        }
        openCamera();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode != PERMISSION) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) openCamera();
        else hint.setText("PhoneBox Lite needs the camera to scan the code. You can paste the link instead.");
    }

    @Override protected void onPause() {
        super.onPause();
        closeCamera();
        if (decodeThread != null) { decodeThread.quit(); decodeThread = null; }
    }

    private void openCamera() {
        if (camera != null) return;
        try {
            int back = -1, any = -1;
            Camera.CameraInfo info = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if (any < 0) any = i;
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK && back < 0) back = i;
            }
            int id = back >= 0 ? back : any;
            if (id < 0) { hint.setText("This tablet has no camera. Paste the link instead."); return; }
            camera = Camera.open(id);
            Camera.getCameraInfo(id, info);
            camera.setDisplayOrientation(displayOrientation(info));
            Camera.Parameters p = camera.getParameters();
            Camera.Size best = pickSize(p.getSupportedPreviewSizes());
            if (best != null) p.setPreviewSize(best.width, best.height);
            List<String> focus = p.getSupportedFocusModes();
            if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            else if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_AUTO)) p.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
            camera.setParameters(p);
            Camera.Size s = camera.getParameters().getPreviewSize();
            previewW = s.width;
            previewH = s.height;
            if (surfaceReady) startPreview();
        } catch (Exception e) {
            closeCamera();
            hint.setText("Can't open the camera (" + e.getMessage() + "). Paste the link instead.");
        }
    }

    /** About 640×480: plenty for a QR code on a screen, and light to decode on an old tablet. */
    private static Camera.Size pickSize(List<Camera.Size> sizes) {
        if (sizes == null || sizes.isEmpty()) return null;
        Camera.Size best = null;
        long bestScore = Long.MAX_VALUE;
        for (Camera.Size s : sizes) {
            long score = Math.abs((long) s.width * s.height - 640L * 480L);
            if (score < bestScore) { bestScore = score; best = s; }
        }
        return best;
    }

    private int displayOrientation(Camera.CameraInfo info) {
        int degrees = 0;
        switch (getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90: degrees = 90; break;
            case Surface.ROTATION_180: degrees = 180; break;
            case Surface.ROTATION_270: degrees = 270; break;
            default: break;
        }
        if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) return (360 - (info.orientation + degrees) % 360) % 360;
        return (info.orientation - degrees + 360) % 360;
    }

    private void startPreview() {
        try {
            camera.setPreviewDisplay(holder);
            camera.startPreview();
            requestFrame();
            autoFocusLoop();
        } catch (Exception e) {
            hint.setText("Can't start the camera preview (" + e.getMessage() + ").");
        }
    }

    /** Some cameras have no continuous focus: ask for a focus every two seconds. */
    private void autoFocusLoop() {
        if (camera == null || done) return;
        try {
            String mode = camera.getParameters().getFocusMode();
            if (Camera.Parameters.FOCUS_MODE_AUTO.equals(mode)) {
                camera.autoFocus(new Camera.AutoFocusCallback() {
                    @Override public void onAutoFocus(boolean success, Camera c) {
                        main.postDelayed(new Runnable() { @Override public void run() { autoFocusLoop(); } }, 2000);
                    }
                });
            }
        } catch (RuntimeException ignored) {
        }
    }

    private void requestFrame() {
        if (camera != null && !done) camera.setOneShotPreviewCallback(this);
    }

    private void closeCamera() {
        if (camera == null) return;
        try {
            camera.setOneShotPreviewCallback(null);
            camera.cancelAutoFocus();
            camera.stopPreview();
        } catch (RuntimeException ignored) {
        }
        camera.release();
        camera = null;
    }

    @Override public void onPreviewFrame(final byte[] data, Camera c) {
        if (done || decoding || decoder == null) { requestFrame(); return; }
        decoding = true;
        final int w = previewW, h = previewH;
        decoder.post(new Runnable() {
            @Override public void run() {
                String text = null;
                try {
                    // the middle of the picture, where the frame is drawn
                    int side = Math.min(w, h) * 3 / 4, left = (w - side) / 2, top = (h - side) / 2;
                    PlanarYUVLuminanceSource src = new PlanarYUVLuminanceSource(data, w, h, left, top, side, side, false);
                    Result r = reader.decode(new BinaryBitmap(new HybridBinarizer(src)), hints);
                    text = r.getText();
                } catch (Exception ignored) {
                    // no code in this frame
                } finally {
                    reader.reset();
                }
                final String found = text;
                main.post(new Runnable() {
                    @Override public void run() {
                        decoding = false;
                        if (found != null && PairLink.parse(found) != null) {
                            done = true;
                            setResult(RESULT_OK, new Intent().putExtra(EXTRA_LINK, found));
                            finish();
                            return;
                        }
                        if (found != null) hint.setText("That QR code is not a PhoneBox pairing code. Use the right-hand one.");
                        else if (++frames % 40 == 0) hint.setText("Hold the tablet steady, 20–40 cm from the screen, with the whole code inside the frame.");
                        requestFrame();
                    }
                });
            }
        });
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        surfaceReady = true;
        if (camera != null) startPreview();
    }

    @Override public void surfaceChanged(SurfaceHolder h, int format, int width, int height) {}

    @Override public void surfaceDestroyed(SurfaceHolder h) { surfaceReady = false; }
}
