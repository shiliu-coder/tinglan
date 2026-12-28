package com.podbridge.app;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

/**
 * Plays a low-frequency (80 Hz) test tone on the phone while the Xiaomi earbuds
 * measure ear-tip fit (config 60). Playback stops at the latest after 12 s as a
 * safety net even if the caller never calls stop().
 */
final class FitTone {
    private static final String TAG = "PodBridge";
    private static final int SAMPLE_RATE = 48000;
    private static final double FREQ_HZ = 80.0;
    private static final long MAX_MS = 12000;

    private volatile boolean running;
    private AudioTrack track;
    private Thread thread;

    synchronized void start() {
        stop();
        running = true;
        try {
            int min = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            int bufBytes = Math.max(4096, min);
            final AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build())
                    .setBufferSizeInBytes(bufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            track = t;
            t.play();
            thread = new Thread(() -> {
                final int frames = 480; // 10 ms chunk
                short[] pcm = new short[frames];
                double phase = 0;
                long deadline = System.currentTimeMillis() + MAX_MS;
                try {
                    while (running && System.currentTimeMillis() < deadline) {
                        for (int i = 0; i < pcm.length; i++) {
                            pcm[i] = (short) Math.round(Math.sin(phase) * 11000);
                            phase += 2 * Math.PI * FREQ_HZ / SAMPLE_RATE;
                            if (phase > 2 * Math.PI) phase -= 2 * Math.PI;
                        }
                        int n = t.write(pcm, 0, pcm.length);
                        if (n < 0) break;
                    }
                } catch (Throwable e) {
                    Log.w(TAG, "fit tone playback failed: " + e);
                }
            }, "fit-tone");
            thread.setDaemon(true);
            thread.start();
        } catch (Throwable e) {
            Log.w(TAG, "fit tone unavailable: " + e);
            running = false;
            track = null;
        }
    }

    synchronized void stop() {
        running = false;
        AudioTrack t = track;
        track = null;
        Thread th = thread;
        thread = null;
        if (t != null) {
            try {
                t.pause();
            } catch (Throwable ignored) {
            }
            try {
                t.flush();
            } catch (Throwable ignored) {
            }
            try {
                t.release();
            } catch (Throwable ignored) {
            }
        }
        if (th != null && th != Thread.currentThread()) {
            try {
                th.join(150);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
