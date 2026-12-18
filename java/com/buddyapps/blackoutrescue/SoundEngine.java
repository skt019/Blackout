package com.buddyapps.blackoutrescue;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 100% offline procedural tactical sound & dark ambient synth engine using AudioTrack.
 */
public class SoundEngine {
    private static final int SAMPLE_RATE = 22050;

    private final SettingsManager settings;
    private final ExecutorService sfxExecutor = Executors.newFixedThreadPool(4);
    private final short[] pcmShoot;
    private final short[] pcmEnemyShoot;
    private final short[] pcmHit;
    private final short[] pcmExplosion;
    private final short[] pcmRescue;
    private final short[] pcmReload;
    private final short[] pcmVictory;
    private final short[] pcmDefeat;
    private final short[] pcmClick;
    private final short[] pcmFlashbang;

    private volatile boolean musicRunning = false;
    private Thread musicThread;
    private volatile boolean released = false;

    public SoundEngine(SettingsManager settings) {
        this.settings = settings;
        pcmShoot = genGunshot(0.11f, 950f, 180f, 0.75f);
        pcmEnemyShoot = genGunshot(0.10f, 700f, 140f, 0.55f);
        pcmHit = genToneNoise(0.06f, 320f, 110f, 0.50f);
        pcmExplosion = genExplosion(0.45f);
        pcmRescue = genChime(new float[]{523.25f, 659.25f, 783.99f, 1046.5f}, 0.08f, 0.55f);
        pcmReload = genReload(0.26f);
        pcmVictory = genChime(new float[]{440f, 554.37f, 659.25f, 880f}, 0.12f, 0.6f);
        pcmDefeat = genChime(new float[]{330f, 277.18f, 220f, 164.81f}, 0.15f, 0.6f);
        pcmClick = genTone(0.03f, 880f, 1120f, 0.3f);
        pcmFlashbang = genFlashbang(0.32f);
    }

    public void playShoot() { playPcm(pcmShoot, 1.0f); }
    public void playEnemyShoot() { playPcm(pcmEnemyShoot, 0.7f); }
    public void playHit() { playPcm(pcmHit, 0.85f); }
    public void playExplosion() { playPcm(pcmExplosion, 1.0f); }
    public void playRescue() { playPcm(pcmRescue, 1.0f); }
    public void playReload() { playPcm(pcmReload, 0.9f); }
    public void playVictory() { playPcm(pcmVictory, 1.0f); }
    public void playDefeat() { playPcm(pcmDefeat, 1.0f); }
    public void playClick() { playPcm(pcmClick, 0.7f); }
    public void playFlashbang() { playPcm(pcmFlashbang, 0.95f); }

    private void playPcm(final short[] samples, final float gain) {
        if (released || !settings.isSfxEnabled()) return;
        final float vol = (settings.getSfxVolume() / 100f) * gain;
        if (vol <= 0.01f) return;

        sfxExecutor.execute(() -> {
            if (released) return;
            AudioTrack track = null;
            try {
                int byteLen = samples.length * 2;
                int minBuf = AudioTrack.getMinBufferSize(
                        SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                int bufSize = Math.max(byteLen, minBuf);
                track = new AudioTrack(
                        new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build(),
                        new AudioFormat.Builder()
                                .setSampleRate(SAMPLE_RATE)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build(),
                        bufSize,
                        AudioTrack.MODE_STATIC,
                        AudioManager.AUDIO_SESSION_ID_GENERATE);
                track.write(samples, 0, samples.length);
                track.setVolume(Math.min(1f, vol));
                track.play();
                long waitMs = (long) ((samples.length * 1000L) / SAMPLE_RATE) + 35L;
                Thread.sleep(waitMs);
            } catch (Throwable ignored) {
            } finally {
                if (track != null) {
                    try {
                        track.stop();
                        track.release();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    public synchronized void updateMusicState() {
        boolean shouldRun = !released && settings.isMusicEnabled() && settings.getMusicVolume() > 0;
        if (shouldRun && !musicRunning) {
            startMusic();
        } else if (!shouldRun && musicRunning) {
            stopMusic();
        }
    }

    public synchronized void startMusic() {
        if (released || musicRunning || !settings.isMusicEnabled()) return;
        musicRunning = true;
        musicThread = new Thread(() -> {
            AudioTrack track = null;
            try {
                int chunkSamples = SAMPLE_RATE / 4; // 0.25s chunks
                int minBuf = AudioTrack.getMinBufferSize(
                        SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                int bufSize = Math.max(chunkSamples * 4, minBuf);
                track = new AudioTrack(
                        new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build(),
                        new AudioFormat.Builder()
                                .setSampleRate(SAMPLE_RATE)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build(),
                        bufSize,
                        AudioTrack.MODE_STREAM,
                        AudioManager.AUDIO_SESSION_ID_GENERATE);
                track.play();

                short[] buf = new short[chunkSamples];
                double phase1 = 0, phase2 = 0, phasePulse = 0;
                int step = 0;
                // Dark tactical minor progression (A1, F1, G1, E1)
                double[] bassNotes = {55.0, 55.0, 43.65, 43.65, 49.0, 49.0, 41.2, 41.2};
                double[] arpNotes = {220.0, 261.63, 329.63, 261.63, 174.61, 220.0, 261.63, 220.0};

                while (musicRunning && !released) {
                    if (!settings.isMusicEnabled()) {
                        Thread.sleep(100);
                        continue;
                    }
                    float vol = (settings.getMusicVolume() / 100f) * 0.26f;
                    track.setVolume(vol);

                    double bassF = bassNotes[(step / 4) % bassNotes.length];
                    double arpF = arpNotes[step % arpNotes.length];
                    for (int i = 0; i < chunkSamples; i++) {
                        double t = (double) i / chunkSamples;
                        double env = Math.exp(-t * 3.2);
                        phase1 += 2.0 * Math.PI * bassF / SAMPLE_RATE;
                        phase2 += 2.0 * Math.PI * (bassF * 1.5) / SAMPLE_RATE;
                        phasePulse += 2.0 * Math.PI * arpF / SAMPLE_RATE;
                        double drone = Math.sin(phase1) * 0.55 + Math.sin(phase2) * 0.22;
                        double pulse = Math.sin(phasePulse) * 0.16 * env;
                        double val = (drone + pulse) * 0.5;
                        buf[i] = (short) (Math.max(-1.0, Math.min(1.0, val)) * 32000);
                    }
                    track.write(buf, 0, chunkSamples);
                    step++;
                }
            } catch (Throwable ignored) {
            } finally {
                if (track != null) {
                    try {
                        track.stop();
                        track.release();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "TacticalAmbience");
        musicThread.setDaemon(true);
        musicThread.start();
    }

    public synchronized void stopMusic() {
        musicRunning = false;
        if (musicThread != null) {
            musicThread.interrupt();
            musicThread = null;
        }
    }

    public void release() {
        released = true;
        stopMusic();
        sfxExecutor.shutdownNow();
    }

    private short[] genGunshot(float sec, float fStart, float fEnd, float amp) {
        int n = (int) (SAMPLE_RATE * sec);
        short[] out = new short[n];
        Random r = new Random(1337);
        double phase = 0;
        for (int i = 0; i < n; i++) {
            float p = (float) i / n;
            float env = (float) Math.pow(1.0 - p, 2.5);
            float f = fStart + (fEnd - fStart) * p;
            phase += 2.0 * Math.PI * f / SAMPLE_RATE;
            double noise = r.nextDouble() * 2.0 - 1.0;
            double punch = Math.sin(phase) * (1.0 - p * 0.7);
            double s = (noise * 0.65 + punch * 0.55) * env * amp;
            out[i] = (short) (Math.max(-1, Math.min(1, s)) * 32767);
        }
        return out;
    }

    private short[] genToneNoise(float sec, float fStart, float fEnd, float amp) {
        int n = (int) (SAMPLE_RATE * sec);
        short[] out = new short[n];
        Random r = new Random(42);
        double phase = 0;
        for (int i = 0; i < n; i++) {
            float p = (float) i / n;
            float env = 1.0f - p;
            phase += 2.0 * Math.PI * (fStart + (fEnd - fStart) * p) / SAMPLE_RATE;
            double s = (Math.sin(phase) * 0.6 + (r.nextDouble() * 2 - 1) * 0.4) * env * amp;
            out[i] = (short) (Math.max(-1, Math.min(1, s)) * 32767);
        }
        return out;
    }

    private short[] genExplosion(float sec) {
        int n = (int) (SAMPLE_RATE * sec);
        short[] out = new short[n];
        Random r = new Random(99);
        double low = 0;
        double phase = 0;
        for (int i = 0; i < n; i++) {
            float p = (float) i / n;
            float env = (float) Math.pow(1.0 - p, 1.8);
            double raw = r.nextDouble() * 2.0 - 1.0;
            low = low * 0.85 + raw * 0.15;
            phase += 2.0 * Math.PI * (120.0 - 80.0 * p) / SAMPLE_RATE;
            double s = (low * 0.8 + Math.sin(phase) * 0.5) * env * 0.9;
            out[i] = (short) (Math.max(-1, Math.min(1, s)) * 32767);
        }
        return out;
    }

    private short[] genFlashbang(float sec) {
        int n = (int) (SAMPLE_RATE * sec);
        short[] out = new short[n];
        Random r = new Random(777);
        double phase = 0;
        for (int i = 0; i < n; i++) {
            float p = (float) i / n;
            float env = (float) Math.pow(1.0 - p, 1.5);
            phase += 2.0 * Math.PI * (1800.0 - 600.0 * p) / SAMPLE_RATE;
            double s = (Math.sin(phase) * 0.55 + (r.nextDouble() * 2 - 1) * 0.45) * env * 0.7;
            out[i] = (short) (Math.max(-1, Math.min(1, s)) * 32767);
        }
        return out;
    }

    private short[] genReload(float sec) {
        int n = (int) (SAMPLE_RATE * sec);
        short[] out = new short[n];
        Random r = new Random(515);
        for (int i = 0; i < n; i++) {
            float p = (float) i / n;
            double env = 0;
            if (p < 0.18f) env = Math.sin(p / 0.18f * Math.PI);
            else if (p > 0.55f && p < 0.78f) env = Math.sin((p - 0.55f) / 0.23f * Math.PI);
            double s = (Math.sin(i * 0.35) * 0.5 + (r.nextDouble() * 2 - 1) * 0.5) * env * 0.65;
            out[i] = (short) (Math.max(-1, Math.min(1, s)) * 32767);
        }
        return out;
    }

    private short[] genChime(float[] freqs, float noteSec, float amp) {
        int perNote = (int) (SAMPLE_RATE * noteSec);
        short[] out = new short[perNote * freqs.length];
        for (int k = 0; k < freqs.length; k++) {
            double phase = 0;
            for (int i = 0; i < perNote; i++) {
                float p = (float) i / perNote;
                float env = (float) Math.sin(Math.min(1f, p * 4f) * Math.PI * 0.5) * (1f - p * 0.6f);
                phase += 2.0 * Math.PI * freqs[k] / SAMPLE_RATE;
                double s = (Math.sin(phase) * 0.75 + Math.sin(phase * 2.0) * 0.25) * env * amp;
                out[k * perNote + i] = (short) (Math.max(-1, Math.min(1, s)) * 32767);
            }
        }
        return out;
    }

    private short[] genTone(float sec, float f1, float f2, float amp) {
        int n = (int) (SAMPLE_RATE * sec);
        short[] out = new short[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            float p = (float) i / n;
            phase += 2.0 * Math.PI * (f1 + (f2 - f1) * p) / SAMPLE_RATE;
            double s = Math.sin(phase) * (1f - p) * amp;
            out[i] = (short) (Math.max(-1, Math.min(1, s)) * 32767);
        }
        return out;
    }
}
