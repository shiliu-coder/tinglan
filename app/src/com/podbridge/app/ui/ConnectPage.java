package com.podbridge.app.ui;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.Session;

import java.util.ArrayList;
import java.util.List;

/** Tab 3: permissions, paired devices, and connection control. */
public final class ConnectPage extends Page {
    private boolean showAllDevices;
    private Ui.Row permRow;
    private TextView errorView;

    public ConnectPage(Host host) {
        super(host);
    }

    private boolean granted(String permission) {
        return ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean permOk() {
        return granted(Manifest.permission.BLUETOOTH_CONNECT) && granted(Manifest.permission.BLUETOOTH_SCAN)
                && granted(Manifest.permission.ACCESS_FINE_LOCATION);
    }

    // ---- structure key -----------------------------------------------------
    @Override
    protected String key(Session.State st, PodRuntime.Connection conn) {
        StringBuilder k = new StringBuilder();
        k.append(conn.ordinal()).append('|').append(permOk() ? 'p' : '-').append('|')
                .append(rt.isBluetoothEnabled() ? 'b' : '-').append('|').append(showAllDevices ? 'a' : '-');
        if (conn != PodRuntime.Connection.DISCONNECTED) k.append('|').append(rt.address() == null ? "" : rt.address());
        k.append('|');
        for (PodRuntime.DeviceEntry d : rt.bondedDevices()) {
            k.append(d.name).append('\u0001').append(d.address).append(d.airpods ? "1" : "0")
                    .append(d.systemConnected == null ? "?" : d.systemConnected ? "1" : "0").append('\u0002');
        }
        return k.toString();
    }

    // ---- rebuild -----------------------------------------------------------
    @Override
    protected void rebuild(Session.State st, PodRuntime.Connection conn) {
        permRow = null;
        errorView = null;
        boolean ok = permOk();
        boolean bt = rt.isBluetoothEnabled();

        addLargeTitle("连接");

        LinearLayout pc = Ui.column(ctx);
        permRow = Ui.itemRow(ctx, "蓝牙权限", ok ? "已授权" : "需要蓝牙连接、扫描（与定位）权限",
                ok ? "重新授权" : "授权", !ok, host::requestCorePermissions);
        pc.addView(permRow.view);
        if (!bt) {
            addSeparated(pc, Ui.item(ctx, "蓝牙", "未开启", "去开启", true, true, () -> host.openPage("bluetooth", 0)));
        }
        if (conn == PodRuntime.Connection.CONNECTING) {
            addSeparated(pc, Ui.item(ctx, "正在连接…", rt.address(), "取消", false, true, () -> rt.disconnect()));
        }
        errorView = Ui.text(ctx, "", 13, ctx.getColor(R.color.danger), false);
        errorView.setLineSpacing(0f, 1.2f);
        String initialErr = (conn == PodRuntime.Connection.DISCONNECTED && rt.error() != null) ? rt.error() : "";
        errorView.setText(initialErr);
        errorView.setVisibility(initialErr.isEmpty() ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams elp = Ui.matchWrap();
        elp.setMargins(0, Ui.dp(ctx, 2), 0, Ui.dp(ctx, 2));
        pc.addView(errorView, elp);

        List<PodRuntime.DeviceEntry> all = bt ? rt.bondedDevices() : new ArrayList<>();
        List<PodRuntime.DeviceEntry> apple = new ArrayList<>();
        for (PodRuntime.DeviceEntry d : all) if (d.airpods) apple.add(d);
        // If nothing is named AirPods/Beats (for example the buds were renamed),
        // fall back to showing every bonded device so the accessory is not hidden.
        boolean fallbackAll = !apple.isEmpty() ? showAllDevices : !all.isEmpty();
        List<PodRuntime.DeviceEntry> shown = fallbackAll ? all : apple;
        if (!bt) {
            addSeparated(pc, Ui.text(ctx, "蓝牙未开启，请先打开系统蓝牙。", 13, ctx.getColor(R.color.sub), false));
        } else if (shown.isEmpty()) {
            addSeparated(pc, Ui.text(ctx, "未发现已配对的 AirPods / Beats 设备。请先在系统“蓝牙”里配对并连接耳机。", 13, ctx.getColor(R.color.sub), false));
        } else {
            if (apple.isEmpty()) {
                addSeparated(pc, Ui.text(ctx, "没有名称含 AirPods / Beats 的已配对设备（可能被改过名），下面列出全部已配对设备供尝试。", 13, ctx.getColor(R.color.sub), false));
            }
            for (PodRuntime.DeviceEntry d : shown) {
                boolean connectingThis = conn == PodRuntime.Connection.CONNECTING && d.address.equals(rt.address());
                boolean connectedThis = conn == PodRuntime.Connection.CONNECTED && d.address.equals(rt.address());
                String sys = d.systemConnected == null ? ""
                        : d.systemConnected ? "系统蓝牙已连接 · " : "系统蓝牙未连接，请先连接 · ";
                String sub = sys + d.address + (d.airpods ? "" : " · 非 AirPods，可能连不上");
                String title = d.name;
                String savedName = rt.profileName(d.address);
                if (savedName != null && !savedName.isEmpty()) title = savedName;
                View item;
                if (connectingThis) {
                    item = Ui.item(ctx, title, sub, "取消", false, true, () -> rt.disconnect());
                } else if (connectedThis) {
                    item = Ui.item(ctx, title, sub, "断开", false, true, () -> rt.disconnect());
                } else {
                    item = Ui.item(ctx, title, sub, "连接", true, conn != PodRuntime.Connection.CONNECTING && bt,
                            () -> rt.connect(d.address));
                }
                addSeparated(pc, item);
            }
        }
        if (bt && !apple.isEmpty()) {
            final int allCount = all.size();
            final int appleCount = apple.size();
            String toggleLabel = showAllDevices ? "只看 AirPods" : "显示其他设备";
            String toggleSub = showAllDevices ? "显示全部已配对设备（" + allCount + " 个）" : "只显示 AirPods / Beats（" + appleCount + " 个）";
            addSeparated(pc, Ui.item(ctx, null, toggleSub, toggleLabel, false, true, () -> {
                showAllDevices = !showAllDevices;
                refresh();
            }));
        }
        TextView connHint = Ui.text(ctx, "提示：点“连接”前，请先在系统“蓝牙”里连接 AirPods（开盖或佩戴）；AirPods Pro 3 需系统为 Android 17 / HyperOS 4 并授予“附近的设备”权限。", 12, ctx.getColor(R.color.sub), false);
        connHint.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams chlp = Ui.matchWrap();
        chlp.topMargin = Ui.dp(ctx, 6);
        pc.addView(connHint, chlp);
        addCard("耳机与连接", pc);

        LinearLayout ic = Ui.column(ctx);
        addSeparated(ic, Ui.kv(ctx, "应用版本", appVersion()));
        addSeparated(ic, Ui.kv(ctx, "控制通道", "L2CAP PSM 0x1001"));
        addSeparated(ic, Ui.kv(ctx, "系统", "Android " + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）"));
        String note = Build.VERSION.SDK_INT >= 37
                ? "✓ 系统版本满足免 root 直连要求（Android 17 / HyperOS 4）"
                : "⚠ 低于 Android 17：L2CAP 0x1001 需要 Android 16 QPR3 或特定厂商 ROM，否则连接会被系统拒绝。";
        if (rt.isDemo()) note = note + "\n当前为演示数据模式（仅 debug 构建可用）";
        ic.addView(Ui.text(ctx, note, 12, ctx.getColor(R.color.sub), false));
        View refreshBtn = Ui.button(ctx, "刷新状态", false);
        Ui.clickable(refreshBtn, () -> {
            rt.onPermissionsChanged();
            refresh();
        });
        LinearLayout.LayoutParams rlp = Ui.wrap();
        rlp.topMargin = Ui.dp(ctx, 6);
        ic.addView(refreshBtn, rlp);
        addCard("系统与协议", ic);
    }

    private String appVersion() {
        try {
            String v = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            return v == null ? "0.3.0" : v;
        } catch (Throwable e) {
            return "0.2.1";
        }
    }

    // ---- bind (in place) ---------------------------------------------------
    @Override
    protected void bind(Session.State st, PodRuntime.Connection conn) {
        boolean ok = permOk();
        if (permRow != null) {
            syncText(permRow.sub, ok ? "已授权" : "需要蓝牙连接、扫描（与定位）权限");
            Ui.styleButton(ctx, permRow.button, ok ? "重新授权" : "授权", !ok);
        }
        if (errorView != null) {
            String err = (conn == PodRuntime.Connection.DISCONNECTED && rt.error() != null) ? rt.error() : "";
            syncText(errorView, err);
            errorView.setVisibility(err.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }
}
