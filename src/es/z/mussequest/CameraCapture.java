package es.z.mussequest;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Collections;

/**
 * Captura un fotograma de las cámaras frontales passthrough de Quest 3
 * con la Passthrough Camera API de Horizon OS (Camera2, v74+).
 * Permiso: horizonos.permission.HEADSET_CAMERA (solo passthrough) o
 * android.permission.CAMERA. El passthrough debe estar activado.
 * Identifica la cámara passthrough por el vendor tag de Meta
 * com.meta.extra_metadata.camera_source == 0; si no se puede leer,
 * usa la primera cámara disponible.
 */
public class CameraCapture {

    public interface Callback {
        void onJpeg(byte[] jpeg);
        void onError(String msg);
    }

    private final Context ctx;
    private HandlerThread thread;
    private Handler handler;
    private CameraDevice device;
    private ImageReader reader;
    private boolean done;

    public CameraCapture(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public void captureOne(Callback cb) {
        done = false;
        thread = new HandlerThread("musse-camera");
        thread.start();
        handler = new Handler(thread.getLooper());
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            String[] ids = cm.getCameraIdList();
            if (ids == null || ids.length == 0) {
                fail(cb, "No hay cámaras accesibles en el visor.");
                return;
            }
            String chosen = null;
            for (String id : ids) {
                try {
                    CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                    Integer src = null;
                    try {
                        CameraCharacteristics.Key<int[]> key =
                                new CameraCharacteristics.Key<>(
                                        "com.meta.extra_metadata.camera_source", int[].class);
                        int[] v = ch.get(key);
                        if (v != null && v.length > 0) src = v[0];
                    } catch (Exception ignored) {}
                    if (src != null && src == 0) { chosen = id; break; }
                } catch (Exception ignored) {}
            }
            if (chosen == null) chosen = ids[0];

            CameraCharacteristics ch = cm.getCameraCharacteristics(chosen);
            Size size = pickSize(ch);
            reader = ImageReader.newInstance(size.getWidth(), size.getHeight(),
                    ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(r -> {
                Image img = null;
                try {
                    img = r.acquireLatestImage();
                    if (img == null || done) return;
                    byte[] jpeg = yuvToJpeg(img);
                    done = true;
                    cleanup();
                    if (jpeg != null) cb.onJpeg(jpeg);
                    else cb.onError("No he podido convertir la foto de la cámara.");
                } catch (Exception e) {
                    if (!done) { done = true; cleanup(); cb.onError("Error leyendo la cámara."); }
                } finally {
                    if (img != null) img.close();
                }
            }, handler);

            cm.openCamera(chosen, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cam) {
                    device = cam;
                    try {
                        cam.createCaptureSession(
                                Collections.singletonList(reader.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                                    @Override public void onConfigured(CameraCaptureSession s) {
                                        try {
                                            CaptureRequest.Builder b = cam.createCaptureRequest(
                                                    CameraDevice.TEMPLATE_PREVIEW);
                                            b.addTarget(reader.getSurface());
                                            s.capture(b.build(), null, handler);
                                            // segundo fotograma por si el primero sale oscuro
                                            handler.postDelayed(() -> {
                                                if (!done) {
                                                    try { s.capture(b.build(), null, handler); }
                                                    catch (Exception ignored) {}
                                                }
                                            }, 700);
                                        } catch (Exception e) {
                                            fail(cb, "La cámara no ha podido capturar.");
                                        }
                                    }
                                    @Override public void onConfigureFailed(CameraCaptureSession s) {
                                        fail(cb, "La cámara no se ha podido configurar. "
                                                + "¿Está el passthrough activado?");
                                    }
                                }, handler);
                    } catch (Exception e) {
                        fail(cb, "Error abriendo la sesión de cámara.");
                    }
                }
                @Override public void onDisconnected(CameraDevice cam) {
                    cam.close();
                    fail(cb, "Cámara desconectada.");
                }
                @Override public void onError(CameraDevice cam, int error) {
                    cam.close();
                    fail(cb, "La cámara ha dado error (" + error + "). "
                            + "Revisa el permiso de cámara del visor y el passthrough.");
                }
            }, handler);

            handler.postDelayed(() -> {
                if (!done) fail(cb, "La cámara no ha respondido. Revisa permiso y passthrough.");
            }, 12000);
        } catch (SecurityException e) {
            fail(cb, "Sin permiso de cámara del visor. Acepta el permiso y prueba otra vez.");
        } catch (CameraAccessException e) {
            fail(cb, "No se puede acceder a la cámara: " + e.getMessage());
        } catch (Exception e) {
            fail(cb, "Error de cámara inesperado.");
        }
    }

    private Size pickSize(CameraCharacteristics ch) {
        try {
            android.hardware.camera2.params.StreamConfigurationMap map =
                    ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map != null) {
                Size[] sizes = map.getOutputSizes(ImageFormat.YUV_420_888);
                Size best = null;
                if (sizes != null) {
                    for (Size s : sizes) {
                        // Concreta y probada por Meta: 1280x960 (4:3)
                        if (s.getWidth() == 1280 && s.getHeight() == 960) return s;
                        if (best == null || (long) s.getWidth() * s.getHeight()
                                < (long) best.getWidth() * best.getHeight()) best = s;
                    }
                }
                if (best != null) return best;
            }
        } catch (Exception ignored) {}
        return new Size(1280, 960);
    }

    private byte[] yuvToJpeg(Image img) {
        try {
            int w = img.getWidth(), h = img.getHeight();
            Image.Plane[] planes = img.getPlanes();
            ByteBuffer yBuf = planes[0].getBuffer();
            ByteBuffer uBuf = planes[1].getBuffer();
            ByteBuffer vBuf = planes[2].getBuffer();
            int ySize = yBuf.remaining(), uSize = uBuf.remaining(), vSize = vBuf.remaining();
            byte[] nv21 = new byte[ySize + uSize + vSize];
            yBuf.get(nv21, 0, ySize);
            vBuf.get(nv21, ySize, vSize);
            uBuf.get(nv21, ySize + vSize, uSize);
            YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21, w, h, null);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            yuv.compressToJpeg(new Rect(0, 0, w, h), 82, out);
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    private void fail(Callback cb, String msg) {
        if (done) return;
        done = true;
        cleanup();
        cb.onError(msg);
    }

    private void cleanup() {
        try { if (device != null) device.close(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        device = null; reader = null;
        if (thread != null) { thread.quitSafely(); thread = null; }
    }
}
