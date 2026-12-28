package com.podbridge.app;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: cycles the listening mode while connected. */
public final class PodTileService extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        refresh();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onClick() {
        super.onClick();
        PodRuntime rt = PodRuntime.peek();
        if (rt != null && rt.connection() == PodRuntime.Connection.CONNECTED) {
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
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        PodRuntime rt = PodRuntime.peek();
        boolean connected = rt != null && rt.connection() == PodRuntime.Connection.CONNECTED;
        tile.setLabel("耳机降噪");
        tile.setSubtitle(connected ? "点击切换模式" : "打开 PodBridge");
        tile.setState(connected ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
    }
}
