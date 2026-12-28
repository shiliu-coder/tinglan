package com.podbridge.app;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Plays a short pure tone for the in-app hearing screening. Stereo output
 * isolates the tested ear (left channel or right channel only). Kept separate
 * from FitTone because both amplitude and frequency vary per presentation.
 */
public final class HearingTonePlayer {
    private static final String TAG = "PodBridge";
    private static final int SAMPLE_RATE = 48000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private int generation;

    public synchronized void stop() {
        running = false;
        generation++;
    }

    public synchronized void play(final int freqHz, final int levelDb, final boolean rightEar,
                           final long durationMs, final Runnable onDone) {
        running = false;
        generation++;
        final int myGen = generation;
        running = true;
        final double amp = 0.004 + 0.50 * Math.pow(Math.max(0, Math.min(100, levelDb)) / 100.0, 1.8);
        Thread t = new Thread(() -> {
            AudioTrack track = null;
            boolean played = false;
            try {
                int min = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT);
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setSampleRate(SAMPLE_RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .build())
                        .setBufferSizeInBytes(Math.max(4096, min))
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build();
                track.play();
                int totalFrames = (int) (SAMPLE_RATE * durationMs / 1000);
                int fade = Math.min(480, Math.max(1, totalFrames / 4));
                int chunkFrames = 480;
                short[] pcm = new short[chunkFrames * 2];
                double phase = 0;
                double dphase = 2 * Math.PI * Math.max(50, freqHz) / SAMPLE_RATE;
                int frame = 0;
                while (running && myGen == generation && frame < totalFrames) {
                    int n = Math.min(chunkFrames, totalFrames - frame);
                    for (int i = 0; i < n; i++) {
                        int gf = frame + i;
                        double env = 1.0;
                        if (gf < fade) env = gf / (double) fade;
                        else if (gf >= totalFrames - fade) env = (totalFrames - 1 - gf) / (double) fade;
                        short sample = (short) Math.round(Math.sin(phase) * amp * 32767.0 * env);
                        pcm[i * 2] = (short) (rightEar ? 0 : sample);
                        pcm[i * 2 + 1] = (short) (rightEar ? sample : 0);
                        phase += dphase;
                        if (phase > 2 * Math.PI) phase -= 2 * Math.PI;
                    }
                    int written = track.write(pcm, 0, n * 2);
                    if (written < 0) break;
                    frame += n;
                }
                played = frame > 0;
            } catch (Throwable e) {
                Log.w(TAG, "hearing tone playback failed: " + e);
            } finally {
                if (track != null) {
                    try {
                        track.pause();
                    } catch (Throwable ignored) {
                    }
                    try {
                        track.flush();
                    } catch (Throwable ignored) {
                    }
                    try {
                        track.release();
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (!played && running && myGen == generation) {
                try {
                    Thread.sleep(durationMs);
                } catch (InterruptedException ignored) {
                }
            }
            main.post(() -> {
                if (myGen == generation && onDone != null) onDone.run();
            });
        }, "hearing-tone");
        t.setDaemon(true);
        t.start();
    }
}
