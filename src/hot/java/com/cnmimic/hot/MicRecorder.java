package com.cnmimic.hot;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Native LWJGL OpenAL (ALC11) 16kHz 16-bit mono PCM microphone recorder.
 * Uses OpenAL Soft directly instead of javax.sound.sampled / DirectSound so it NEVER
 * conflicts with Minecraft's OpenAL engine or freezes the Windows message pump.
 */
public final class MicRecorder {
    public static final int SPECTRUM_BANDS = 24;
    private static final int SAMPLE_RATE = AudioSimilarityEngine.SAMPLE_RATE;

    private volatile boolean recording = false;
    private volatile float liveLevel = 0f;
    private final float[] liveSpectrum = new float[SPECTRUM_BANDS];

    private long captureDevice = 0L;
    private Thread captureThread = null;
    private float[] sampleBuf = new float[SAMPLE_RATE * 10];
    private int sampleCount = 0;
    private final Object bufLock = new Object();

    public static List<String> listInputDevices() {
        List<String> names = new ArrayList<>();
        names.add(""); // "" = system default OpenAL capture device
        try {
            List<String> alDevs = ALUtil.getStringList(0L, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER);
            if (alDevs != null) {
                for (String d : alDevs) {
                    if (d != null && !d.isBlank() && !names.contains(d)) {
                        names.add(d);
                    }
                }
            }
        } catch (Throwable t) {
            System.err.println("[CnMimic] OpenAL listInputDevices failed: " + t.getMessage());
        }
        return names;
    }

    public boolean isRecording() {
        return recording;
    }

    public float getLiveLevel() {
        return liveLevel;
    }

    public float[] copyLiveSpectrum() {
        float[] out = new float[SPECTRUM_BANDS];
        synchronized (liveSpectrum) {
            System.arraycopy(liveSpectrum, 0, out, 0, SPECTRUM_BANDS);
        }
        return out;
    }

    /**
     * Computes a normalized time-domain amplitude waveform (bins columns in [0..1]) for any PCM clip.
     */
    public static float[] computeWaveform(float[] pcm, int bins) {
        float[] out = new float[bins];
        if (pcm == null || pcm.length == 0 || bins <= 0) return out;
        float globalMax = 0.05f;
        for (int b = 0; b < bins; b++) {
            int i0 = (int) ((long) b * pcm.length / bins);
            int i1 = (int) ((long) (b + 1) * pcm.length / bins);
            if (i1 <= i0) i1 = Math.min(pcm.length, i0 + 1);
            float peak = 0f;
            for (int i = i0; i < i1; i++) {
                float a = Math.abs(pcm[i]);
                if (a > peak) peak = a;
            }
            out[b] = peak;
            if (peak > globalMax) globalMax = peak;
        }
        for (int b = 0; b < bins; b++) {
            out[b] = Math.min(1.0f, (float) Math.pow(out[b] / globalMax, 0.78));
        }
        return out;
    }

    /**
     * Copies the live recorded waveform mapped across totalTargetSamples into `bins` columns [0..1].
     * Unrecorded future bins remain -1f.
     */
    public float[] copyLiveWaveformTimeline(int bins, int totalTargetSamples) {
        float[] out = new float[bins];
        Arrays.fill(out, -1f);
        if (bins <= 0 || totalTargetSamples <= 0) return out;
        synchronized (bufLock) {
            int count = sampleCount;
            if (count <= 0) return out;
            int filledBins = Math.min(bins, (int) Math.ceil((double) count * bins / totalTargetSamples));
            for (int b = 0; b < filledBins; b++) {
                int i0 = (int) ((long) b * totalTargetSamples / bins);
                int i1 = (int) ((long) (b + 1) * totalTargetSamples / bins);
                if (i0 >= count) break;
                if (i1 > count) i1 = count;
                float peak = 0f;
                for (int i = i0; i < i1; i++) {
                    float a = Math.abs(sampleBuf[i]);
                    if (a > peak) peak = a;
                }
                out[b] = Math.min(1.0f, (float) Math.pow(Math.min(1.0f, peak * 2.4f), 0.78));
            }
        }
        return out;
    }

    public synchronized boolean startRecording(String preferredDeviceName) {
        stopAndDiscard();
        long dev = 0L;
        try {
            if (preferredDeviceName != null && !preferredDeviceName.isBlank()) {
                dev = ALC11.alcCaptureOpenDevice(preferredDeviceName, SAMPLE_RATE, AL10.AL_FORMAT_MONO16, SAMPLE_RATE);
            }
            if (dev == 0L) {
                dev = ALC11.alcCaptureOpenDevice((CharSequence) null, SAMPLE_RATE, AL10.AL_FORMAT_MONO16, SAMPLE_RATE);
            }
            if (dev == 0L) {
                System.err.println("[CnMimic] OpenAL alcCaptureOpenDevice returned 0 (no mic available).");
                return false;
            }
            ALC11.alcCaptureStart(dev);
        } catch (Throwable t) {
            System.err.println("[CnMimic] OpenAL mic open failed: " + t.getMessage());
            if (dev != 0L) {
                try { ALC11.alcCaptureCloseDevice(dev); } catch (Throwable ignored) {}
            }
            return false;
        }

        synchronized (bufLock) {
            sampleBuf = new float[SAMPLE_RATE * 10];
            sampleCount = 0;
        }
        synchronized (liveSpectrum) {
            Arrays.fill(liveSpectrum, 0f);
        }
        this.captureDevice = dev;
        this.recording = true;
        this.liveLevel = 0f;

        final long capDev = dev;
        captureThread = new Thread(() -> {
            short[] sbuf = new short[2048];
            float[] fbuf = new float[2048];
            while (recording) {
                try {
                    int avail = ALC10.alcGetInteger(capDev, ALC11.ALC_CAPTURE_SAMPLES);
                    if (avail > 0) {
                        int n = Math.min(avail, sbuf.length);
                        ALC11.alcCaptureSamples(capDev, sbuf, n);
                        double sum = 0.0;
                        for (int i = 0; i < n; i++) {
                            float f = sbuf[i] / 32768.0f;
                            fbuf[i] = f;
                            sum += f * f;
                        }
                        synchronized (bufLock) {
                            if (sampleCount + n > sampleBuf.length) {
                                sampleBuf = Arrays.copyOf(sampleBuf, Math.max(sampleBuf.length * 2, sampleCount + n));
                            }
                            System.arraycopy(fbuf, 0, sampleBuf, sampleCount, n);
                            sampleCount += n;
                        }
                        float rms = (float) Math.sqrt(sum / n);
                        liveLevel = Math.min(1.0f, rms * 4.2f);
                        if (n >= 256) {
                            updateLiveSpectrum(fbuf, n);
                        } else {
                            synchronized (bufLock) {
                                if (sampleCount >= 256) {
                                    updateLiveSpectrum(sampleBuf, sampleCount);
                                }
                            }
                        }
                    } else {
                        Thread.sleep(12L);
                    }
                } catch (Throwable ignored) {
                    break;
                }
            }
        }, "CnMimic-OpenALCapture");
        captureThread.setDaemon(true);
        captureThread.start();
        return true;
    }

    public synchronized float[] stopAndGetPcm() {
        stopInternal();
        synchronized (bufLock) {
            float[] res = Arrays.copyOf(sampleBuf, sampleCount);
            sampleCount = 0;
            return res;
        }
    }

    public synchronized void stopAndDiscard() {
        stopInternal();
        synchronized (bufLock) {
            sampleCount = 0;
        }
    }

    private void stopInternal() {
        recording = false;
        if (captureThread != null) {
            try { captureThread.join(350); } catch (Throwable ignored) {}
            captureThread = null;
        }
        if (captureDevice != 0L) {
            try { ALC11.alcCaptureStop(captureDevice); } catch (Throwable ignored) {}
            try { ALC11.alcCaptureCloseDevice(captureDevice); } catch (Throwable ignored) {}
            captureDevice = 0L;
        }
        liveLevel = 0f;
    }

    private void updateLiveSpectrum(float[] samples, int count) {
        if (count < 256) return;
        float[] bands = computeSpectrum24(samples, Math.max(0, count - 256));
        synchronized (liveSpectrum) {
            for (int i = 0; i < SPECTRUM_BANDS; i++) {
                liveSpectrum[i] = Math.max(bands[i], liveSpectrum[i] * 0.72f);
            }
        }
    }

    /**
     * Computes 24 log-spaced normalized frequency bars [0..1] from 256 samples @ 16kHz.
     */
    public static float[] computeSpectrum24(float[] pcm, int offset) {
        float[] out = new float[SPECTRUM_BANDS];
        if (pcm == null || pcm.length < 256) return out;
        int n = 256;
        int start = Math.max(0, Math.min(offset, pcm.length - n));
        float[] re = new float[n];
        float[] im = new float[n];
        for (int i = 0; i < n; i++) {
            float hann = (float) (0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / (n - 1)));
            re[i] = pcm[start + i] * hann;
        }
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float tr = re[i]; re[i] = re[j]; re[j] = tr;
                float ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2.0 * Math.PI / len;
            float wlenRe = (float) Math.cos(ang);
            float wlenIm = (float) Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                float wRe = 1.0f, wIm = 0.0f;
                int half = len >> 1;
                for (int j = 0; j < half; j++) {
                    float uRe = re[i + j], uIm = im[i + j];
                    float vRe = re[i + j + half] * wRe - im[i + j + half] * wIm;
                    float vIm = re[i + j + half] * wIm + im[i + j + half] * wRe;
                    re[i + j] = uRe + vRe; im[i + j] = uIm + vIm;
                    re[i + j + half] = uRe - vRe; im[i + j + half] = uIm - vIm;
                    float nr = wRe * wlenRe - wIm * wlenIm;
                    float ni = wRe * wlenIm + wIm * wlenRe;
                    wRe = nr; wIm = ni;
                }
            }
        }
        double minBin = 1.0, maxBin = 115.0;
        for (int b = 0; b < SPECTRUM_BANDS; b++) {
            double f0 = minBin * Math.pow(maxBin / minBin, (double) b / SPECTRUM_BANDS);
            double f1 = minBin * Math.pow(maxBin / minBin, (double) (b + 1) / SPECTRUM_BANDS);
            int k0 = Math.max(1, (int) Math.floor(f0));
            int k1 = Math.min(n / 2, Math.max(k0, (int) Math.ceil(f1)));
            double sum = 0.0;
            for (int k = k0; k <= k1; k++) {
                sum += Math.sqrt(re[k] * re[k] + im[k] * im[k]);
            }
            double avg = sum / Math.max(1, k1 - k0 + 1);
            double val = Math.log1p(avg * 0.45) / 2.35;
            out[b] = (float) Math.max(0.0, Math.min(1.0, val));
        }
        return out;
    }
}
