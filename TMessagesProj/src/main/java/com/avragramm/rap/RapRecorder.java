package com.avragramm.rap;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import org.telegram.messenger.FileLog;

import java.io.File;
import java.nio.ByteBuffer;

/**
 * Records a Rap Lab round on this phone and mixes it into one AAC file (.m4a):
 * track "out" = what this phone sends (my voice with effects, plus the beat while I am the one rapping),
 * track "in" = what comes from the other side (their voice, plus the beat while they rap).
 * Both are kept at 24 kHz mono, at most {@link #MAX_SEC} seconds.
 */
public final class RapRecorder {

    public static final int SR = 24000;
    public static final int MAX_SEC = 6 * 60;

    private final short[] out = new short[SR * MAX_SEC];
    private final short[] in = new short[SR * MAX_SEC];
    private int outLen, inLen;
    private double outFrac, inFrac;
    private final long startNs = System.nanoTime();

    private int expected() {
        return (int) Math.min(out.length, (System.nanoTime() - startNs) / 1_000_000_000.0 * SR);
    }

    /** Mono 16-bit at any rate → 24 kHz, kept in step with the wall clock (gaps filled with silence). */
    public void addOut(short[] s, int n, int rate) {
        synchronized (out) {
            int[] r = add(out, outLen, outFrac, s, n, rate);
            outLen = r[0];
            outFrac = r[1] / 1e6;
        }
    }

    public void addIn(short[] s, int n, int rate) {
        synchronized (in) {
            int[] r = add(in, inLen, inFrac, s, n, rate);
            inLen = r[0];
            inFrac = r[1] / 1e6;
        }
    }

    private int[] add(short[] dst, int len, double frac, short[] s, int n, int rate) {
        int exp = expected();
        if (len < exp - SR / 10) len = exp - SR / 20; // the stream paused: silence
        double step = rate / (double) SR;
        double pos = frac;
        while (pos < n - 1 && len < dst.length) {
            int i = (int) pos;
            float f = (float) (pos - i);
            dst[len++] = (short) (s[i] + (s[i + 1] - s[i]) * f);
            pos += step;
        }
        return new int[]{len, (int) ((pos - n) * 1e6) < 0 ? 0 : (int) ((pos - n) * 1e6)};
    }

    public float seconds() {
        return Math.max(outLen, inLen) / (float) SR;
    }

    /** Mixes both tracks and writes AAC-LC 128 kbps in an MP4 container. Background thread. */
    public boolean encode(File file) {
        int len = Math.max(outLen, inLen);
        if (len < SR) return false;
        short[] mix = new short[len];
        float peak = 1;
        float[] tmp = new float[len];
        for (int i = 0; i < len; i++) {
            float v = (i < outLen ? out[i] : 0) + (i < inLen ? in[i] : 0) * 1.1f;
            tmp[i] = v;
            peak = Math.max(peak, Math.abs(v));
        }
        float g = peak > 30000 ? 30000f / peak : 1f;
        for (int i = 0; i < len; i++) mix[i] = (short) (tmp[i] * g);
        MediaCodec codec = null;
        MediaMuxer muxer = null;
        try {
            MediaFormat fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SR, 1);
            fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, 128_000);
            fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            muxer = new MediaMuxer(file.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int track = -1;
            boolean inputDone = false, muxing = false;
            int pos = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                if (!inputDone) {
                    int ix = codec.dequeueInputBuffer(10_000);
                    if (ix >= 0) {
                        ByteBuffer b = codec.getInputBuffer(ix);
                        b.clear();
                        int count = Math.min(b.remaining() / 2, Math.min(4096, len - pos));
                        for (int i = 0; i < count; i++) {
                            short v = mix[pos + i];
                            b.put((byte) v);
                            b.put((byte) (v >> 8));
                        }
                        long pts = pos * 1_000_000L / SR;
                        pos += count;
                        if (pos >= len) {
                            codec.queueInputBuffer(ix, 0, count * 2, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(ix, 0, count * 2, pts, 0);
                        }
                    }
                }
                int ox = codec.dequeueOutputBuffer(info, 10_000);
                if (ox == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxing = true;
                } else if (ox >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(ox);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                    if (info.size > 0 && muxing) {
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        muxer.writeSampleData(track, ob, info);
                    }
                    codec.releaseOutputBuffer(ox, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            return false;
        } finally {
            try {
                if (codec != null) {
                    codec.stop();
                    codec.release();
                }
            } catch (Throwable ignore) {
            }
            try {
                if (muxer != null) {
                    muxer.stop();
                    muxer.release();
                }
            } catch (Throwable ignore) {
            }
        }
    }
}
