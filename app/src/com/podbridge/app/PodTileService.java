package com.podbridge.app;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.podbridge.app.core.Controls;

/** Quick Settings tile: cycles the listening mode while connected. */
public final class PodTileService extends TileService {
    @Override
    public void onStartListening() {
        try {
            super.onStartListening();
            refresh();
        } catch (Throwable ignored) {
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onClick() {
        try {
            super.onClick();
            PodRuntime rt = PodRuntime.peek();
            if (rt != null && rt.connection() == PodRuntime.Connection.CONNECTED && !rt.thirdPartyMode()) {
                rt.cycleListeningMode();
            } else {
                Intent intent = new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                if (Build.VERSION.SDK_INT >= 34) {
                    startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE));
                } else {
                    startActivityAndCollapse(intent);
                }
            }
            refresh();
        } catch (Throwable ignored) {
        }
    }

    private void refresh() {
        try {
            Tile tile = getQsTile();
            if (tile == null) return;
            PodRuntime rt = PodRuntime.peek();
            boolean connected = rt != null && rt.connection() == PodRuntime.Connection.CONNECTED;
            tile.setLabel("听澜 · 耳机降噪");
            String subtitle = "打开听澜";
            boolean controllable = false;
            if (connected) {
                if (rt.thirdPartyMode()) {
                    subtitle = "第三方耳机 · 打开听澜";
                } else if (rt.xiaomiMode()) {
                    PodRuntime.XiaomiState xs = rt.xiaomi();
                    subtitle = (xs.noiseMode >= 0 ? com.podbridge.app.core.XiaomiProtocol.noiseName(xs.noiseMode) + " · " : "") + "点击切换";
                    controllable = true;
                } else {
                    Controls.ListeningMode lm = Controls.ListeningMode.fromByte(rt.state().listeningMode());
                    subtitle = (lm != null ? lm.label + " · " : "") + "点击切换";
                    controllable = true;
                }
            }
            tile.setSubtitle(subtitle);
            tile.setState(controllable ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            tile.updateTile();
        } catch (Throwable ignored) {
        }
    }
}
