package com.podbridge.app.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.podbridge.app.HearingTonePlayer;
import com.podbridge.app.R;
import com.podbridge.app.core.HearingTest;

import java.util.Locale;

/**
 * Guided in-app hearing screening dialog. It is explicitly a screening aid,
 * not Apple's guided hearing test or a medical audiogram.
 */
public final class HearingTestDialog {
    private HearingTestDialog() {
    }

    public interface Callback {
        void onApply(int[][] bands);
    }

    /** Called exactly once when the screening reaches its result (before the user taps apply). */
    public interface Finished {
        void onFinished(int[][] bands);
    }

    public static void show(Context ctx, final Callback cb) {
        show(ctx, cb, null);
    }

    public static void show(Context ctx, final Callback cb, final Finished finished) {
        final Controller c = new Controller(ctx, cb, finished);
        c.buildAndShow();
    }

    private static final class Controller {
        final Context ctx;
        final Callback cb;
        final Finished finished;
        boolean finishedNotified;
        final HearingTest test = new HearingTest();
        final HearingTonePlayer player = new HearingTonePlayer();
        final Handler main = new Handler(Looper.getMainLooper());
        AlertDialog dialog;
        TextView progress, status, result, note;
        Button replayBtn, heardBtn, notHeardBtn, applyBtn;
        boolean presenting;

        Controller(Context ctx, Callback cb, Finished finished) {
            this.ctx = ctx;
            this.cb = cb;
            this.finished = finished;
        }

        void buildAndShow() {
            int pad = Ui.dp(ctx, 20);
            LinearLayout col = Ui.column(ctx);
            col.setPadding(pad, Ui.dp(ctx, 8), pad, 0);

            note = Ui.text(ctx, "依次测试左/右耳 500、1000、2000、4000、8000 Hz：听到测试音点「听到了」，没听到点「没听到」。结果仅用于个人记录与填写助听器听力图参考；这是应用内筛查，不是苹果官方听力测试，也不能替代医院检查。",
                    12, ctx.getColor(R.color.sub), false);
            note.setLineSpacing(0f, 1.2f);
            col.addView(note);

            progress = Ui.text(ctx, "", 15, ctx.getColor(R.color.text), true);
            LinearLayout.LayoutParams plp = Ui.matchWrap();
            plp.topMargin = Ui.dp(ctx, 10);
            col.addView(progress, plp);

            status = Ui.text(ctx, "", 13, ctx.getColor(R.color.sub), false);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.topMargin = Ui.dp(ctx, 4);
            col.addView(status, slp);

            LinearLayout row = Ui.row(ctx);
            LinearLayout.LayoutParams rlp = Ui.matchWrap();
            rlp.topMargin = Ui.dp(ctx, 12);
            replayBtn = new Button(ctx);
            replayBtn.setText("重播");
            replayBtn.setOnClickListener(v -> {
                if (!presenting && !test.isDone()) present();
            });
            row.addView(replayBtn);
            notHeardBtn = new Button(ctx);
            notHeardBtn.setText("没听到");
            notHeardBtn.setOnClickListener(v -> answer(false));
            LinearLayout.LayoutParams nlp = Ui.wrap();
            nlp.setMarginStart(Ui.dp(ctx, 6));
            row.addView(notHeardBtn, nlp);
            heardBtn = new Button(ctx);
            heardBtn.setText("听到了");
            heardBtn.setOnClickListener(v -> answer(true));
            LinearLayout.LayoutParams hlp = Ui.wrap();
            hlp.setMarginStart(Ui.dp(ctx, 6));
            row.addView(heardBtn, hlp);
            col.addView(row, rlp);

            result = Ui.text(ctx, "", 13, ctx.getColor(R.color.text), false);
            result.setLineSpacing(0f, 1.25f);
            result.setVisibility(View.GONE);
            LinearLayout.LayoutParams reslp = Ui.matchWrap();
            reslp.topMargin = Ui.dp(ctx, 12);
            col.addView(result, reslp);

            applyBtn = new Button(ctx);
            applyBtn.setText("填入听力图");
            applyBtn.setVisibility(View.GONE);
            applyBtn.setOnClickListener(v -> {
                if (test.isDone() && cb != null) {
                    cb.onApply(test.bands());
                    dialog.dismiss();
                }
            });
            LinearLayout.LayoutParams alp = Ui.wrap();
            alp.topMargin = Ui.dp(ctx, 8);
            col.addView(applyBtn, alp);

            dialog = new AlertDialog.Builder(ctx)
                    .setTitle("听力自测（应用内筛查）")
                    .setView(col)
                    .setNegativeButton("关闭", null)
                    .create();
            dialog.setOnDismissListener(d -> player.stop());
            dialog.show();
            present();
        }

        void present() {
            if (test.isDone()) {
                showResult();
                return;
            }
            presenting = true;
            updateProgress();
            status.setText("正在播放测试音…");
            heardBtn.setEnabled(false);
            notHeardBtn.setEnabled(false);
            replayBtn.setEnabled(false);
            final int ear = test.ear();
            final int freq = test.freqHz();
            final int level = test.level();
            player.play(freq, level, ear == 1, 1100, () -> {
                if (dialog == null || !dialog.isShowing()) return;
                presenting = false;
                if (test.isDone()) {
                    showResult();
                    return;
                }
                heardBtn.setEnabled(true);
                notHeardBtn.setEnabled(true);
                replayBtn.setEnabled(true);
                status.setText("刚刚播放：" + freq + " Hz · " + level + " dB HL —— 是否听到？");
            });
        }

        void answer(boolean heard) {
            if (presenting || test.isDone()) return;
            // Lock the buttons immediately: the next tone is scheduled shortly after,
            // and a double tap must not submit two answers for the same presentation.
            presenting = true;
            heardBtn.setEnabled(false);
            notHeardBtn.setEnabled(false);
            replayBtn.setEnabled(false);
            HearingTest.Step step = test.respond(heard);
            if (step.allDone) {
                showResult();
                return;
            }
            updateProgress();
            if (step.frequencyDone) {
                status.setText("已完成该频点（听阈 " + step.threshold + " dB HL），准备下一项…");
                main.postDelayed(() -> {
                    if (dialog != null && dialog.isShowing() && !test.isDone()) present();
                }, 600);
            } else {
                status.setText("准备下一次测试音…");
                main.postDelayed(() -> {
                    if (dialog != null && dialog.isShowing() && !test.isDone()) present();
                }, 250);
            }
        }

        void updateProgress() {
            if (test.isDone()) {
                progress.setText("测试完成");
                return;
            }
            progress.setText(String.format(Locale.ROOT, "%s · %d Hz · %d dB HL · 进度 %d/%d · 第 %d 次",
                    test.ear() == 0 ? "左耳" : "右耳", test.freqHz(), test.level(),
                    test.completedSteps(), HearingTest.TOTAL_STEPS, test.presentations() + 1));
        }

        void showResult() {
            presenting = false;
            heardBtn.setEnabled(false);
            notHeardBtn.setEnabled(false);
            replayBtn.setEnabled(false);
            updateProgress();
            status.setText(finished != null
                    ? "筛查完成，结果已保存在本机；如需填入助听器听力图，点击「填入听力图」。"
                    : "筛查完成；如需填入助听器听力图，点击「填入听力图」。");
            int[][] m = test.measured();
            int[][] b = test.bands();
            if (!finishedNotified && finished != null) {
                finishedNotified = true;
                try {
                    finished.onFinished(b);
                } catch (Throwable ignored) {
                }
            }
            StringBuilder sb = new StringBuilder();
            sb.append("实测听阈（dB HL）：\n");
            sb.append("左耳：");
            for (int i = 0; i < HearingTest.TEST_FREQS.length; i++) {
                if (i > 0) sb.append(" / ");
                sb.append(HearingTest.TEST_FREQS[i]).append(" Hz ").append(m[0][i]);
            }
            sb.append("\n右耳：");
            for (int i = 0; i < HearingTest.TEST_FREQS.length; i++) {
                if (i > 0) sb.append(" / ");
                sb.append(HearingTest.TEST_FREQS[i]).append(" Hz ").append(m[1][i]);
            }
            sb.append("\n\n写入听力图 8 段（250/500/1k/2k/3k/4k/6k/8k Hz）：\n");
            sb.append("左耳：").append(join(b[0]));
            sb.append("\n右耳：").append(join(b[1]));
            result.setText(sb.toString());
            result.setVisibility(View.VISIBLE);
            applyBtn.setVisibility(View.VISIBLE);
        }

        static String join(int[] v) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < v.length; i++) {
                if (i > 0) sb.append(' ');
                sb.append(v[i]);
            }
            return sb.toString();
        }
    }
}
