package com.podbridge.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.util.List;

/**
 * Media transport (ear detection / stem presses) and conversation-awareness
 * volume ducking.
 *
 * On modern Android a plain app cannot inject global media keys
 * (AudioManager.dispatchMediaKeyEvent is restricted to system UIDs /
 * MEDIA_CONTENT_CONTROL). The supported route is a NotificationListenerService:
 * once the user grants notification access, MediaSessionManager lets us grab
 * the active MediaController and call transportControls directly. Legacy key
 * injection stays as a best-effort fallback when access is not granted.
 */
final class MediaKeys {
    private static final String PREFS = PodRuntime.PREFS;
    private static final String KEY_SAVED_VOLUME = "duck_saved";
    private static final float DUCK_FRACTION = 0.4f;

    private enum Action {PLAY, PAUSE, PLAY_PAUSE, NEXT, PREVIOUS}

    private MediaKeys() {
    }

    static void play(Context c) {
        send(c, Action.PLAY);
    }

    static void pause(Context c) {
        send(c, Action.PAUSE);
    }

    static void playPause(Context c) {
        send(c, Action.PLAY_PAUSE);
    }

    static void next(Context c) {
        send(c, Action.NEXT);
    }

    static void previous(Context c) {
        send(c, Action.PREVIOUS);
    }

    private static void send(Context ctx, Action action) {
        if (sendViaSession(ctx, action)) return;
        int keyCode;
        switch (action) {
            case PLAY: keyCode = KeyEvent.KEYCODE_MEDIA_PLAY; break;
            case PAUSE: keyCode = KeyEvent.KEYCODE_MEDIA_PAUSE; break;
            case NEXT: keyCode = KeyEvent.KEYCODE_MEDIA_NEXT; break;
            case PREVIOUS: keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS; break;
            case PLAY_PAUSE:
            default: keyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; break;
        }
        dispatchLegacy(ctx, keyCode);
    }

    /** Preferred path: control the active media session through notification-access trust. */
    private static boolean sendViaSession(Context ctx, Action action) {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return false;
            ComponentName listener = new ComponentName(ctx, PodNotificationListener.class);
            List<MediaController> sessions = msm.getActiveSessions(listener);
            MediaController controller = pickController(sessions);
            if (controller == null) return false;
            MediaController.TransportControls tc = controller.getTransportControls();
            if (tc == null) return false;
            PlaybackState ps = controller.getPlaybackState();
            int state = ps == null ? PlaybackState.STATE_NONE : ps.getState();
            boolean playing = state == PlaybackState.STATE_PLAYING
                    || state == PlaybackState.STATE_BUFFERING
                    || state == PlaybackState.STATE_CONNECTING;
            switch (action) {
                case PLAY:
                    if (!playing) tc.play();
                    return true;
                case PAUSE:
                    tc.pause();
                    return true;
                case PLAY_PAUSE:
                    if (playing) tc.pause();
                    else tc.play();
                    return true;
                case NEXT:
                    tc.skipToNext();
                    return true;
                case PREVIOUS:
                    tc.skipToPrevious();
                    return true;
                default:
                    return false;
            }
        } catch (SecurityException e) {
            // notification access not granted (or revoked)
            return false;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Current media title/artist for the home media row; null when unavailable. */
    static String nowPlaying(Context ctx) {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return null;
            ComponentName listener = new ComponentName(ctx, PodNotificationListener.class);
            List<MediaController> sessions = msm.getActiveSessions(listener);
            MediaController controller = pickController(sessions);
            if (controller == null) return null;
            MediaMetadata md = controller.getMetadata();
            if (md == null) return null;
            CharSequence title = md.getText(MediaMetadata.METADATA_KEY_TITLE);
            CharSequence artist = md.getText(MediaMetadata.METADATA_KEY_ARTIST);
            if (title == null || title.length() == 0) return null;
            if (artist == null || artist.length() == 0) return title.toString();
            return title + " — " + artist;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Human-readable playback state of the current session; null when no session exists. */
    static String playbackStateLabel(Context ctx) {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return null;
            ComponentName listener = new ComponentName(ctx, PodNotificationListener.class);
            List<MediaController> sessions = msm.getActiveSessions(listener);
            MediaController controller = pickController(sessions);
            if (controller == null) return null;
            PlaybackState ps = controller.getPlaybackState();
            if (ps == null) return null;
            switch (ps.getState()) {
                case PlaybackState.STATE_PLAYING: return "播放中";
                case PlaybackState.STATE_PAUSED: return "已暂停";
                case PlaybackState.STATE_BUFFERING: return "缓冲中";
                case PlaybackState.STATE_CONNECTING: return "连接中";
                case PlaybackState.STATE_STOPPED: return "已停止";
                case PlaybackState.STATE_FAST_FORWARDING: return "快进中";
                case PlaybackState.STATE_REWINDING: return "快退中";
                case PlaybackState.STATE_SKIPPING_TO_NEXT: return "切歌中";
                case PlaybackState.STATE_SKIPPING_TO_PREVIOUS: return "切歌中";
                default: return null;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static MediaController pickController(List<MediaController> sessions) {
        if (sessions == null || sessions.isEmpty()) return null;
        MediaController fallback = null;
        for (MediaController c : sessions) {
            if (c == null || c.getTransportControls() == null) continue;
            PlaybackState ps = c.getPlaybackState();
            int state = ps == null ? PlaybackState.STATE_NONE : ps.getState();
            if (state == PlaybackState.STATE_PLAYING
                    || state == PlaybackState.STATE_BUFFERING
                    || state == PlaybackState.STATE_CONNECTING) {
                return c;
            }
            if (fallback == null) fallback = c;
        }
        return fallback;
    }

    private static void dispatchLegacy(Context ctx, int keyCode) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        long now = SystemClock.uptimeMillis();
        try {
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        } catch (Throwable ignored) {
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
            } catch (Throwable ignored) {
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
        } catch (Throwable ignored) {
        }
    }
}
