package es.z.mussequest;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Mezcla el clip de vídeo (MP4 sin audio) con la pregunta grabada en WAV
 * (PCM16 mono 16 kHz de VoiceEngine) codificándola a AAC en un MP4 final.
 * Si algo falla devuelve null y el llamante adjunta vídeo + WAV aparte.
 */
public class AudioMuxer {

    public static File mux(File videoMp4, File wav, File outDir) {
        MediaExtractor extractor = null;
        MediaMuxer muxer = null;
        MediaCodec aac = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(videoMp4.getAbsolutePath());
            int vTrack = -1;
            MediaFormat vFormat = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) { vTrack = i; vFormat = f; break; }
            }
            if (vTrack < 0) return null;
            extractor.selectTrack(vTrack);

            byte[] pcm = readWavPcm(wav);
            if (pcm == null || pcm.length < 3200) return null;

            File out = new File(outDir, "quest-clip-audio-" + System.currentTimeMillis() + ".mp4");
            muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outVideo = muxer.addTrack(vFormat);

            MediaFormat aFmt = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC, 16000, 1);
            aFmt.setInteger(MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            aFmt.setInteger(MediaFormat.KEY_BIT_RATE, 48000);
            aFmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
            aac = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            aac.configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            aac.start();

            // Primero codifica todo el audio para conocer el formato de salida
            // y poder añadir la pista antes de arrancar el muxer.
            java.util.List<byte[]> aacFrames = new java.util.ArrayList<>();
            java.util.List<Long> aacPts = new java.util.ArrayList<>();
            MediaFormat aOutFormat = encodeAac(aac, pcm, aacFrames, aacPts);
            if (aOutFormat == null) return null;
            int outAudio = muxer.addTrack(aOutFormat);
            muxer.start();

            // Vídeo: copia de muestras
            ByteBuffer buf = ByteBuffer.allocate(1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                int size = extractor.readSampleData(buf, 0);
                if (size < 0) break;
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = extractor.getSampleTime();
                info.flags = (extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                muxer.writeSampleData(outVideo, buf, info);
                extractor.advance();
            }
            // Audio: frames AAC ya codificados
            for (int i = 0; i < aacFrames.size(); i++) {
                byte[] fr = aacFrames.get(i);
                ByteBuffer ab = ByteBuffer.wrap(fr);
                info.offset = 0;
                info.size = fr.length;
                info.presentationTimeUs = aacPts.get(i);
                info.flags = 0;
                muxer.writeSampleData(outAudio, ab, info);
            }
            muxer.stop();
            return out.length() > 1024 ? out : null;
        } catch (Exception e) {
            return null;
        } finally {
            try { if (aac != null) { aac.stop(); aac.release(); } } catch (Exception ignored) {}
            try { if (muxer != null) muxer.release(); } catch (Exception ignored) {}
            try { if (extractor != null) extractor.release(); } catch (Exception ignored) {}
        }
    }

    private static MediaFormat encodeAac(MediaCodec codec, byte[] pcm,
                                         java.util.List<byte[]> frames,
                                         java.util.List<Long> pts) {
        MediaFormat outFormat = null;
        int offset = 0;
        long samples = 0;
        boolean inputDone = false, outputDone = false;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long deadline = System.currentTimeMillis() + 30000;
        while (!outputDone && System.currentTimeMillis() < deadline) {
            if (!inputDone) {
                int idx = codec.dequeueInputBuffer(10_000);
                if (idx >= 0) {
                    ByteBuffer in = codec.getInputBuffer(idx);
                    in.clear();
                    int chunk = Math.min(in.capacity(), pcm.length - offset);
                    if (chunk <= 0) {
                        codec.queueInputBuffer(idx, 0, 0,
                                samples * 1_000_000L / 16000,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inputDone = true;
                    } else {
                        in.put(pcm, offset, chunk);
                        codec.queueInputBuffer(idx, 0, chunk,
                                samples * 1_000_000L / 16000, 0);
                        offset += chunk;
                        samples += chunk / 2;
                    }
                }
            }
            int oidx = codec.dequeueOutputBuffer(info, 10_000);
            if (oidx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                outFormat = codec.getOutputFormat();
            } else if (oidx >= 0) {
                if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    ByteBuffer ob = codec.getOutputBuffer(oidx);
                    ob.position(info.offset);
                    ob.limit(info.offset + info.size);
                    byte[] fr = new byte[info.size];
                    ob.get(fr);
                    frames.add(fr);
                    pts.add(info.presentationTimeUs);
                }
                codec.releaseOutputBuffer(oidx, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
            }
        }
        return frames.isEmpty() ? null : outFormat;
    }

    /** Lee el PCM de un WAV con cabecera estándar de 44 bytes. */
    private static byte[] readWavPcm(File wav) {
        try (FileInputStream in = new FileInputStream(wav)) {
            byte[] all = new byte[(int) wav.length()];
            int read = 0;
            while (read < all.length) {
                int n = in.read(all, read, all.length - read);
                if (n < 0) break;
                read += n;
            }
            if (read <= 44) return null;
            // Busca el chunk "data" por si la cabecera varía
            int dataOff = 44;
            for (int i = 12; i + 8 < read; i++) {
                if (all[i] == 'd' && all[i + 1] == 'a' && all[i + 2] == 't' && all[i + 3] == 'a') {
                    dataOff = i + 8;
                    break;
                }
            }
            byte[] pcm = new byte[read - dataOff];
            System.arraycopy(all, dataOff, pcm, 0, pcm.length);
            // Asegura orden little-endian (WAV ya lo es; el encoder AAC espera LE)
            ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
            return pcm;
        } catch (Exception e) {
            return null;
        }
    }
}
