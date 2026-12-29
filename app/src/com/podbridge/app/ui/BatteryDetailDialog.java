package com.podbridge.app.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.podbridge.app.PodRuntime;
import com.podbridge.app.R;
import com.podbridge.app.core.BatteryStamp;
import com.podbridge.app.core.BatteryTrend;
import com.podbridge.app.core.CapabilityMatrix;
import com.podbridge.app.core.Session;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * BATT-09 battery detail dialog: trusted readback source/time, box explanation,
 * 6-hour / 7-day timestamped trend and a one-shot refresh with a 1.5s timeout.
 */
public final class BatteryDetailDialog {
    private static final long STALE_MS = 10L * 60L * 1000L;
    private static final long REFRESH_WAIT_MS = 1500L;

    private BatteryDetailDialog() {
    }

    public static void show(Context ctx) {
        new Controller(ctx).open();
    }

    private static final class Controller {
        final Context ctx;
        final PodRuntime rt;
        final Handler main = new Handler(Looper.getMainLooper());
        final LinearLayout host;
        AlertDialog dialog;
        int range;
        boolean busy;
        String message = "";

        Controller(Context ctx) {
            this.ctx = ctx;
            this.rt = PodRuntime.get(ctx);
            this.host = Ui.column(ctx);
        }

        void open() {
            ScrollView sv = new ScrollView(ctx);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            int pad = Tokens.space(ctx, Tokens.SPACE_16);
            sv.setPadding(pad, Tokens.space(ctx, Tokens.SPACE_8), pad, Tokens.space(ctx, Tokens.SPACE_8));
            sv.addView(host, Ui.matchWrap());
            dialog = new AlertDialog.Builder(ctx)
                    .setTitle("电量详情")
                    .setView(sv)
                    .setNegativeButton("关闭", null)
                    .create();
            dialog.setOnDismissListener(d -> main.removeCallbacksAndMessages(null));
            dialog.show();
            try {
                if (dialog.getWindow() != null) {
                    dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
                }
            } catch (Throwable ignored) {
            }
            render();
        }

        void render() {
            host.removeAllViews();
            boolean connected = rt.connection() == PodRuntime.Connection.CONNECTED;
            boolean readout = connected && CapabilityMatrix.readout(rt.family(), CapabilityMatrix.Capability.BATTERY);
            addReadings(readout);
            addTrustLine(connected, readout);
            addRefreshRow(connected);
            addTrend();
            addFooter();
        }

        private void addReadings(boolean readout) {
            LinearLayout row = Ui.row(ctx);
            row.setGravity(Gravity.TOP);
            if (rt.thirdPartyMode()) {
                PodRuntime.ThirdPartyState ts = rt.thirdParty();
                row.addView(readCell("耳机", readout ? ts.battery : -1), cellLp(0));
            } else if (rt.xiaomiMode()) {
                PodRuntime.XiaomiState xs = rt.xiaomi();
                row.addView(readCell("左耳", readout ? xs.left : -1), cellLp(0));
                row.addView(readCell("右耳", readout ? xs.right : -1), cellLp(1));
                row.addView(readCell("充电盒", readout ? xs.caseLevel : -1), cellLp(2));
            } else {
                Session.State st = rt.state();
                if (st.batterySingle != null && st.batteryLeft == null && st.batteryRight == null) {
                    row.addView(readCell("耳机", readout ? st.batterySingle.level : -1), cellLp(0));
                } else {
                    row.addView(readCell("左耳", readout && st.batteryLeft != null ? st.batteryLeft.level : -1), cellLp(0));
                    row.addView(readCell("右耳", readout && st.batteryRight != null ? st.batteryRight.level : -1), cellLp(1));
                    row.addView(readCell("充电盒", readout && st.batteryCase != null ? st.batteryCase.level : -1), cellLp(2));
                }
            }
            host.addView(row);
        }

        private LinearLayout readCell(String label, int level) {
            LinearLayout cell = Ui.column(ctx);
            cell.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(ctx.getColor(R.color.fill));
            bg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_INNER));
            cell.setBackground(bg);
            Tokens.pad(cell, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8);
            cell.addView(Ui.text(ctx, label, Tokens.SP_12, ctx.getColor(R.color.sub), false));
            TextView value = Ui.text(ctx, level >= 0 ? level + "%" : "--", Tokens.SP_24,
                    ctx.getColor(level >= 0 ? R.color.text : R.color.text3), true);
            value.setTypeface(Ui.font(Tokens.WEIGHT_SEMIBOLD));
            value.setIncludeFontPadding(false);
            cell.addView(value, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
            return cell;
        }

        private LinearLayout.LayoutParams cellLp(int index) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (index > 0) lp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            return lp;
        }

        private void addTrustLine(boolean connected, boolean readout) {
            BatteryStamp stamp = rt.batteryStamp();
            long now = System.currentTimeMillis();
            String text;
            int color;
            if (!connected || !readout) {
                text = "更新时间未知";
                color = R.color.sub;
                if (connected && !readout) {
                    CapabilityMatrix.Cell cell = CapabilityMatrix.cell(rt.family(), CapabilityMatrix.Capability.BATTERY);
                    text = "当前型号电量能力：" + cell.status.label + "，暂不提供数字读数";
                }
            } else if (stamp == null || !stamp.known()) {
                text = "更新时间未知";
                color = R.color.sub;
            } else {
                long age = stamp.age(now);
                String source = stamp.displaySource();
                if (age >= STALE_MS) {
                    long mins = Math.max(1L, age / 60_000L);
                    text = source + " · 上次刷新 " + clock(stamp.at) + "（已 " + mins + " 分钟未更新 · 可能已过期）";
                    color = R.color.warn;
                } else {
                    text = source + " · 上次刷新 " + clock(stamp.at) + "（" + ageLabel(age) + "）";
                    color = R.color.sub;
                }
            }
            TextView tv = Ui.text(ctx, text, Tokens.SP_13, ctx.getColor(color), false);
            tv.setLineSpacing(0f, 1.2f);
            host.addView(tv, topMargin(Tokens.space(ctx, Tokens.SPACE_12)));
            addBoxExplanation(connected, readout);
        }

        private void addBoxExplanation(boolean connected, boolean readout) {
            if (rt.thirdPartyMode()) return;
            String text = null;
            if (rt.xiaomiMode()) {
                PodRuntime.XiaomiState xs = rt.xiaomi();
                text = readout && xs.caseLevel >= 0
                        ? "充电盒电量：来自本次小米读回。"
                        : "充电盒电量：本次连接未上报。";
            } else if (!rt.thirdPartyMode()) {
                Session.State st = rt.state();
                boolean hasCase = st.batteryCase != null;
                text = readout && hasCase
                        ? "充电盒电量：来自 AACP 电量事件。"
                        : "充电盒电量：需开盖后读取。";
            }
            if (text != null) {
                TextView tv = Ui.text(ctx, text, Tokens.SP_12, ctx.getColor(R.color.text3), false);
                tv.setLineSpacing(0f, 1.2f);
                host.addView(tv, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
            }
        }

        private void addRefreshRow(boolean connected) {
            LinearLayout row = Ui.row(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView btn = Ui.button(ctx, busy ? "正在读取…" : "刷新一次", false);
            btn.setEnabled(connected && !busy);
            btn.setAlpha(connected && !busy ? 1f : 0.5f);
            if (connected && !busy) {
                Ui.clickable(btn, this::refreshOnce);
            }
            row.addView(btn);
            TextView msg = Ui.text(ctx, message, Tokens.SP_12, ctx.getColor(R.color.text3), false);
            msg.setLineSpacing(0f, 1.15f);
            LinearLayout.LayoutParams mlp = Ui.weight();
            mlp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_12));
            row.addView(msg, mlp);
            host.addView(row, topMargin(Tokens.space(ctx, Tokens.SPACE_12)));
        }

        private void refreshOnce() {
            if (busy) return;
            final BatteryStamp before = rt.batteryStamp();
            busy = true;
            message = "已向耳机请求最新电量…";
            render();
            try {
                if (rt.thirdPartyMode()) rt.refreshThirdParty();
                else rt.refresh();
            } catch (Throwable ignored) {
            }
            main.postDelayed(() -> {
                if (dialog == null || !dialog.isShowing()) return;
                BatteryStamp after = rt.batteryStamp();
                boolean changed = (before == null && after != null && after.known())
                        || (before != null && after != null && !before.equals(after));
                busy = false;
                message = changed ? "已读取最新电量" : "耳机未响应，稍后再试";
                render();
            }, REFRESH_WAIT_MS);
        }

        private void addTrend() {
            TextView title = Ui.text(ctx, "电量趋势", Tokens.SP_15, ctx.getColor(R.color.text), true);
            host.addView(title, topMargin(Tokens.space(ctx, Tokens.SPACE_16)));
            String[] labels = {"近 6 小时", "近 7 天"};
            SegmentedControl seg = new SegmentedControl(ctx, labels, range, i -> {
                if (i == range) return;
                range = i;
                render();
            });
            host.addView(seg, topMargin(Tokens.space(ctx, Tokens.SPACE_8)));
            List<PodRuntime.BatterySample> raw = rt.batteryHistoryFor(rt.address(),
                    !rt.xiaomiMode() && !rt.thirdPartyMode());
            List<BatteryTrend.Sample> samples = new ArrayList<>();
            for (PodRuntime.BatterySample b : raw) {
                samples.add(new BatteryTrend.Sample(b.t, b.left, b.right, b.single));
            }
            long now = System.currentTimeMillis();
            List<BatteryTrend.Point> points = range == 0
                    ? BatteryTrend.sixHours(samples, now)
                    : BatteryTrend.sevenDays(samples, now);
            SparkView chart = new SparkView(ctx);
            LinearLayout.LayoutParams clp = Ui.matchWrap();
            clp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            host.addView(chart, clp);
            if (points.size() >= 2) {
                float[] values = new float[points.size()];
                long[] ts = new long[points.size()];
                float min = 100f, max = 0f;
                for (int i = 0; i < points.size(); i++) {
                    values[i] = points.get(i).value;
                    ts[i] = points.get(i).t;
                    min = Math.min(min, values[i]);
                    max = Math.max(max, values[i]);
                }
                chart.setSeries(values, ts);
                String stat = String.format(Locale.ROOT, "最低 %d%% · 最高 %d%% · 当前 %d%% · 样本 %d",
                        Math.round(min), Math.round(max), Math.round(values[values.length - 1]), points.size());
                if (range == 1) stat += "（按小时聚合，最多 48 点）";
                TextView stats = Ui.text(ctx, stat, Tokens.SP_12, ctx.getColor(R.color.sub), false);
                stats.setLineSpacing(0f, 1.2f);
                host.addView(stats, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
            } else {
                chart.setSeries(new float[0], new long[0]);
                TextView empty = Ui.text(ctx, points.isEmpty() ? "样本不足：近 6 小时还没有可用电量样本" : "样本不足：需要至少 2 个样本",
                        Tokens.SP_12, ctx.getColor(R.color.sub), false);
                host.addView(empty, topMargin(Tokens.space(ctx, Tokens.SPACE_4)));
            }
        }

        private void addFooter() {
            TextView note = Ui.text(ctx,
                    "电量数据来自耳机上报，仅保存在本机，仅作参考，不作为测量依据；充电盒电量单独读取，不计入趋势。",
                    Tokens.SP_12, ctx.getColor(R.color.text3), false);
            note.setLineSpacing(0f, 1.2f);
            host.addView(note, topMargin(Tokens.space(ctx, Tokens.SPACE_12)));
        }

        private LinearLayout.LayoutParams topMargin(int px) {
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = px;
            return lp;
        }

        private static String clock(long t) {
            try {
                return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t));
            } catch (Throwable e) {
                return "--:--";
            }
        }

        private static String ageLabel(long age) {
            if (age < 60_000L) return "刚刚";
            long mins = Math.max(1L, age / 60_000L);
            if (mins < 60L) return mins + " 分钟前";
            return (mins / 60L) + " 小时前";
        }
    }
}
