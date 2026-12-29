package com.podbridge.app;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.podbridge.app.core.CapabilityMatrix;

/**
 * Quick Settings tile: renders from the persisted widget snapshot (cold processes
 * included), shows a short truthful subtitle plus a full state description, and only
 * cycles a mode when the process is hot and the matrix + runtime allow it. Otherwise a
 * tap opens the app at route=home without auto-connecting.
 */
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
            PodWidgets.Snap snap = PodWidgets.load(this);
            PodRuntime rt = PodRuntime.peek();
            boolean snapshotControllable = snap.connected
                    && CapabilityMatrix.modeAllowed(snap.family) && snap.modeCapable;
            boolean hotControllable = rt != null
                    && rt.connection() == PodRuntime.Connection.CONNECTED
                    && rt.modeControllable()
                    && snapshotControllable;
            if (hotControllable) {
                if (PodService.isRunning()) {
                    startService(new Intent(this, PodService.class).setAction(PodService.ACTION_CYCLE));
                } else {
                    rt.cycleListeningMode();
                }
            } else {
                openHome();
            }
            refresh();
        } catch (Throwable ignored) {
        }
    }

    private void openHome() {
        Intent intent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("route", "home")
                .putExtra("noAutoConnect", true);
        if (Build.VERSION.SDK_INT >= 34) {
            // Distinct requestCode + FLAG_UPDATE_CURRENT: requestCode 0 is already used by
            // PodNotify's content intent (same component, extras ignored by filterEquals),
            // which would otherwise drop the noAutoConnect extra on a cold tile tap.
            startActivityAndCollapse(PendingIntent.getActivity(this, 3, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(intent);
        }
    }

    private void refresh() {
        try {
            Tile tile = getQsTile();
            if (tile == null) return;
            PodWidgets.Snap snap = PodWidgets.load(this);
            long now = System.currentTimeMillis();
            tile.setLabel("听澜 · 耳机");
            tile.setSubtitle(PodWidgets.tileSubtitle(snap, now));
            tile.setStateDescription(PodWidgets.tileStateDescription(snap, now));
            boolean controllable = snap.connected
                    && CapabilityMatrix.modeAllowed(snap.family) && snap.modeCapable;
            tile.setState(controllable ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            tile.updateTile();
        } catch (Throwable ignored) {
        }
    }
}
