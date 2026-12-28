package com.podbridge.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.KeyEvent;

/** Media transport (ear detection / stem presses) and conversation-awareness volume ducking. */
final class MediaKeys {
    private static final String PREFS = PodRuntime.PREFS;
    private static final String KEY_SAVED_VOLUME = "duck_saved";
    private static final float DUCK_FRACTION = 0.4f;

    private MediaKeys() {
    }

    static void play(Context c) {
        send(c, KeyEvent.KEYCODE_MEDIA_PLAY);
    }

    static void pause(Context c) {
        send(c, KeyEvent.KEYCODE_MEDIA_PAUSE);
    }

    static void playPause(Context c) {
        send(c, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
    }

    static void next(Context c) {
        send(c, KeyEvent.KEYCODE_MEDIA_NEXT);
    }

    static void previous(Context c) {
        send(c, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
    }

    private static void send(Context ctx, int keyCode) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        long now = SystemClock.uptimeMillis();
        try {
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        } catch (Exception ignored) {
        }
    }

    static void duck(Context ctx) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int current = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (prefs.getInt(KEY_SAVED_VOLUME, -1) < 0) {
            prefs.edit().putInt(KEY_SAVED_VOLUME, current).apply();
        }
        int target = Math.max(0, (int) (max * DUCK_FRACTION));
        if (current > target) {
            try {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
            } catch (Exception ignored) {
            }
        }
    }

    static void restore(Context ctx) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int saved = prefs.getInt(KEY_SAVED_VOLUME, -1);
        if (saved < 0) return;
        prefs.edit().remove(KEY_SAVED_VOLUME).apply();
        try {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, saved, 0);
        } catch (Exception ignored) {
        }
    }
}
