package es.z.mussequest;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Graba un clip MP4 (H.264, sin audio; el audio va aparte en WAV y se
 * mezcla después si se puede) de la cámara passthrough de Quest 3 con la
 * Passthrough Camera API (Camera2). Misma identificación de cámara que
 * CameraCapture (vendor tag com.meta.extra_metadata.camera_source == 0).
 * Además guarda fotogramas clave JPEG como fallback si el chat web no
 * acepta adjuntar vídeo.
 */
public class CameraClipRecorder {

    public interface Callback {
        void onStarted();
        void onStopped(File mp4, List<byte[]> keyframes, long durationMs);
        void onError(String msg);
    }

    private static final int FPS = 12;
    private static final int BITRATE = 1_400_000;

    private final Context ctx;
    private HandlerThread thread;
    private Handler handler;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private MediaCodec codec;
    private MediaMuxer muxer;
    private int track = -1;
    private boolean muxerStarted = false;
    private volatile boolean recording = false;
    private volatile boolean stopping = false;
    private long startNs = 0;
    private long lastFrameNs = 0;
    private long lastKeyframeMs = -10000;
    private File outFile;
    private Callback cb;
    private final List<byte[]> keyframes = new ArrayList<>();
    private int width = 1280, height = 960;

    public CameraClipRecorder(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public boolean isRecording() { return recording; }

    public void start(Callback callback) {
        cb = callback;
        stopping = false;
        keyframes.clear();
        thread = new HandlerThread("musse-clip");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(this::openCamera);
    }

    private void openCamera() {
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            String[] ids = cm.getCameraIdList();
            if (ids == null || ids.length == 0) { fail("No hay cámaras accesibles en el visor."); return; }
            String chosen = null;
            for (String id : ids) {
                try {
                    CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                    CameraCharacteristics.Key<int[]> key = new CameraCharacteristics.Key<>(
                            "com.meta.extra_metadata.camera_source", int[].class);
                    int[] v = ch.get(key);
                    if (v != null && v.length > 0 && v[0] == 0) { chosen = id; break; }
                } catch (Exception ignored) {}
            }
            if (chosen == null) chosen = ids[0];
            Size size = pickSize(cm.getCameraCharacteristics(chosen));
            width = size.getWidth(); height = size.getHeight();
            reader = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 4);
            reader.setOnImageAvailableListener(this::onImage, handler);
            cm.openCamera(chosen, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cam) {
                    device = cam;
                    try {
                        cam.createCaptureSession(Collections.singletonList(reader.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                                    @Override public void onConfigured(CameraCaptureSession s) {
                                        session = s;
                                        try {
                                            setupEncoder();
                                            CaptureRequest.Builder b = cam.createCaptureRequest(
                                                    CameraDevice.TEMPLATE_RECORD);
                                            b.addTarget(reader.getSurface());
                                            s.setRepeatingRequest(b.build(), null, handler);
                                            recording = true;
                                            startNs = System.nanoTime();
                                            cb.onStarted();
                                        } catch (Exception e) {
                                            fail("No he podido empezar a grabar el clip.");
                                        }
                                    }
                                    @Override public void onConfigureFailed(CameraCaptureSession s) {
                                        fail("La cámara no se ha podido configurar. ¿Passthrough activado?");
                                    }
                                }, handler);
                    } catch (Exception e) { fail("Error abriendo la sesión de cámara."); }
                }
                @Override public void onDisconnected(CameraDevice cam) { cam.close(); fail("Cámara desconectada."); }
                @Override public void onError(CameraDevice cam, int error) {
                    cam.close();
                    fail("La cámara ha dado error (" + error + "). Revisa permiso y passthrough.");
                }
            }, handler);
        } catch (SecurityException e) {
            fail("Sin permiso de cámara del visor. Acepta el permiso y prueba otra vez.");
        } catch (Exception e) {
            fail("Error de cámara inesperado al grabar.");
        }
    }

    private void setupEncoder() throws Exception {
        outFile = new File(ctx.getCacheDir(), "quest-clip-" + System.currentTimeMillis() + ".mp4");
        MediaFormat fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, BITRATE);
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        codec.start();
        muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
    }

    private void onImage(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null || !recording || stopping) return;
            long now = System.nanoTime();
            long elapsedMs = (now - startNs) / 1_000_000L;
            // Fotograma clave JPEG cada ~4 s (máx. 4) como fallback
            if (keyframes.size() < 4 && elapsedMs - lastKeyframeMs >= 4000 && elapsedMs > 300) {
                byte[] jpg = yuvToJpeg(img);
                if (jpg != null) { keyframes.add(jpg); lastKeyframeMs = elapsedMs; }
            }
            if (now - lastFrameNs < 1_000_000_000L / FPS) return;
            lastFrameNs = now;
            feedEncoder(img, (now - startNs) / 1000L);
            drainEncoder(false);
        } catch (Exception ignored) {
        } finally {
            if (img != null) img.close();
        }
    }

    private void feedEncoder(Image src, long ptsUs) {
        int idx = codec.dequeueInputBuffer(10_000);
        if (idx < 0) return;
        Image dst = codec.getInputImage(idx);
        if (dst == null) { codec.queueInputBuffer(idx, 0, 0, ptsUs, 0); return; }
        copyYuv(src, dst);
        codec.queueInputBuffer(idx, 0, width * height * 3 / 2, ptsUs, 0);
    }

    private void copyYuv(Image src, Image dst) {
        for (int p = 0; p < 3; p++) {
            Image.Plane sp = src.getPlanes()[p];
            Image.Plane dp = dst.getPlanes()[p];
            ByteBuffer sb = sp.getBuffer(), db = dp.getBuffer();
            int pw = p == 0 ? width : width / 2;
            int ph = p == 0 ? height : height / 2;
            int sRow = sp.getRowStride(), dRow = dp.getRowStride();
            int sPix = sp.getPixelStride(), dPix = dp.getPixelStride();
            for (int y = 0; y < ph; y++) {
                for (int x = 0; x < pw; x++) {
                    int si = y * sRow + x * sPix;
                    int di = y * dRow + x * dPix;
                    if (si < sb.capacity() && di < db.capacity()) db.put(di, sb.get(si));
                }
            }
        }
    }

    private void drainEncoder(boolean end) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            int idx = codec.dequeueOutputBuffer(info, end ? 10_000 : 0);
            if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.getOutputFormat());
                muxer.start();
                muxerStarted = true;
            } else if (idx >= 0) {
                ByteBuffer buf = codec.getOutputBuffer(idx);
                if (buf != null && info.size > 0 && muxerStarted
                        && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    buf.position(info.offset);
                    buf.limit(info.offset + info.size);
                    muxer.writeSampleData(track, buf, info);
                }
                codec.releaseOutputBuffer(idx, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            } else {
                break;
            }
        }
    }

    /** Para y entrega el MP4. Seguro llamarlo desde el hilo UI. */
    public void stop() {
        if (handler == null) return;
        handler.post(() -> {
            if (!recording && codec == null) return;
            stopping = true;
            recording = false;
            long dur = startNs == 0 ? 0 : (System.nanoTime() - startNs) / 1_000_000L;
            try { if (session != null) session.stopRepeating(); } catch (Exception ignored) {}
            try {
                if (codec != null) {
                    int idx = codec.dequeueInputBuffer(50_000);
                    if (idx >= 0) codec.queueInputBuffer(idx, 0, 0,
                            (System.nanoTime() - startNs) / 1000L,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    drainEncoder(true);
                }
            } catch (Exception ignored) {}
            cleanup();
            File f = outFile;
            List<byte[]> keys = new ArrayList<>(keyframes);
            if (f != null && f.exists() && f.length() > 1024) cb.onStopped(f, keys, dur);
            else cb.onError("El clip no se ha podido guardar.");
        });
    }

    /** Descarta sin entregar (salir del modo cámara). */
    public void discard() {
        if (handler == null) { cleanup(); return; }
        handler.post(() -> {
            stopping = true;
            recording = false;
            try { if (session != null) session.stopRepeating(); } catch (Exception ignored) {}
            cleanup();
            if (outFile != null) outFile.delete();
        });
    }

    private void fail(String msg) {
        if (stopping) return;
        stopping = true;
        recording = false;
        cleanup();
        if (cb != null) cb.onError(msg);
    }

    private void cleanup() {
        try { if (session != null) session.close(); } catch (Exception ignored) {}
        try { if (device != null) device.close(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        try { if (codec != null) { codec.stop(); codec.release(); } } catch (Exception ignored) {}
        try { if (muxer != null && muxerStarted) muxer.stop(); } catch (Exception ignored) {}
        try { if (muxer != null) muxer.release(); } catch (Exception ignored) {}
        session = null; device = null; reader = null; codec = null; muxer = null;
        muxerStarted = false; track = -1;
        if (thread != null) { thread.quitSafely(); thread = null; }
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
            // NV21 respetando strides
            byte[] nv21 = new byte[w * h * 3 / 2];
            ByteBuffer yb = planes[0].getBuffer();
            int yRow = planes[0].getRowStride();
            for (int y = 0; y < h; y++) {
                yb.position(y * yRow);
                yb.get(nv21, y * w, Math.min(w, yb.remaining()));
            }
            ByteBuffer vb = planes[2].getBuffer(), ub = planes[1].getBuffer();
            int vRow = planes[2].getRowStride(), uRow = planes[1].getRowStride();
            int vPix = planes[2].getPixelStride(), uPix = planes[1].getPixelStride();
            int off = w * h;
            for (int y = 0; y < h / 2; y++) {
                for (int x = 0; x < w / 2; x++) {
                    nv21[off++] = vb.get(y * vRow + x * vPix);
                    nv21[off++] = ub.get(y * uRow + x * uPix);
                }
            }
            YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21, w, h, null);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            yuv.compressToJpeg(new Rect(0, 0, w, h), 80, out);
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }
}
