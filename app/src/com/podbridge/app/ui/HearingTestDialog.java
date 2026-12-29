package com.podbridge.app.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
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
        LinearLayout resultView, answerRow;
        TextView replayBtn, heardBtn, notHeardBtn, applyBtn;
        boolean presenting;

        Controller(Context ctx, Callback cb, Finished finished) {
            this.ctx = ctx;
            this.cb = cb;
            this.finished = finished;
        }

        void buildAndShow() {
            LinearLayout col = Ui.column(ctx);
            Tokens.pad(col, Tokens.SPACE_16, Tokens.SPACE_16, Tokens.SPACE_16, Tokens.SPACE_8);

            LinearLayout head = Ui.row(ctx);
            head.addView(Ui.text(ctx, "听力自测", Tokens.SP_17, ctx.getColor(R.color.text), true), Ui.weight());
            TextView badge = Ui.text(ctx, "非医疗", Tokens.SP_12, Ui.accentColor(ctx), true);
            Ui.stylePill(badge, Ui.accentColor(ctx), Ui.accentSoftColor(ctx));
            badge.setMinHeight(Ui.dp(ctx, 24));
            badge.setGravity(Gravity.CENTER);
            head.addView(badge);
            col.addView(head);

            TextView subtitle = Ui.text(ctx, "应用内筛查 · 仅作个人记录参考",
                    Tokens.SP_12, ctx.getColor(R.color.text3), false);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            col.addView(subtitle, slp);

            note = Ui.text(ctx, "依次测试左/右耳 500、1000、2000、4000、8000 Hz：听到测试音点「听到了」，没听到点「没听到」。结果仅用于个人记录与填写助听器听力图参考；这是应用内筛查，不是苹果官方听力测试，也不能替代医院检查。",
                    Tokens.SP_12, ctx.getColor(R.color.sub), false);
            note.setLineSpacing(0f, 1.25f);
            LinearLayout.LayoutParams nlp = Ui.matchWrap();
            nlp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
            col.addView(note, nlp);

            progress = Ui.text(ctx, "", Tokens.SP_15, ctx.getColor(R.color.text), true);
            progress.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams plp = Ui.matchWrap();
            plp.topMargin = Tokens.space(ctx, Tokens.SPACE_16);
            col.addView(progress, plp);

            status = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.sub), false);
            status.setLineSpacing(0f, 1.2f);
            LinearLayout.LayoutParams stlp = Ui.matchWrap();
            stlp.topMargin = Tokens.space(ctx, Tokens.SPACE_4);
            col.addView(status, stlp);

            LinearLayout row = Ui.row(ctx);
            answerRow = row;
            LinearLayout.LayoutParams rlp = Ui.matchWrap();
            rlp.topMargin = Tokens.space(ctx, Tokens.SPACE_16);
            replayBtn = Ui.button(ctx, "重播", false);
            Tokens.pad(replayBtn, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8);
            Ui.clickable(replayBtn, () -> {
                if (!presenting && !test.isDone()) present();
            });
            row.addView(replayBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            notHeardBtn = Ui.button(ctx, "没听到", false);
            Tokens.pad(notHeardBtn, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8);
            Ui.clickable(notHeardBtn, () -> answer(false));
            LinearLayout.LayoutParams nblp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            nblp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            row.addView(notHeardBtn, nblp);
            heardBtn = Ui.button(ctx, "听到了", true);
            Tokens.pad(heardBtn, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8, Tokens.SPACE_8);
            Ui.clickable(heardBtn, () -> answer(true));
            LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            hblp.setMarginStart(Tokens.space(ctx, Tokens.SPACE_8));
            row.addView(heardBtn, hblp);
            col.addView(row, rlp);

            LinearLayout resultBox = Ui.column(ctx);
            GradientDrawable resultBg = new GradientDrawable();
            resultBg.setColor(ctx.getColor(R.color.fill));
            resultBg.setCornerRadius(Ui.dp(ctx, Tokens.RADIUS_INNER));
            resultBox.setBackground(resultBg);
            Tokens.pad(resultBox, Tokens.SPACE_12, Tokens.SPACE_12, Tokens.SPACE_12, Tokens.SPACE_12);
            result = Ui.text(ctx, "", Tokens.SP_13, ctx.getColor(R.color.text), false);
            result.setLineSpacing(0f, 1.3f);
            resultBox.addView(result, Ui.matchWrap());
            resultBox.setVisibility(View.GONE);
            resultView = resultBox;
            LinearLayout.LayoutParams reslp = Ui.matchWrap();
            reslp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
            col.addView(resultBox, reslp);

            applyBtn = Ui.button(ctx, "填入听力图", true);
            applyBtn.setVisibility(View.GONE);
            Ui.clickable(applyBtn, () -> {
                if (test.isDone() && cb != null) {
                    cb.onApply(test.bands());
                    dialog.dismiss();
                }
            });
            LinearLayout.LayoutParams alp = Ui.matchWrap();
            alp.topMargin = Tokens.space(ctx, Tokens.SPACE_12);
            col.addView(applyBtn, alp);

            LinearLayout footer = Ui.row(ctx);
            footer.setGravity(Gravity.END);
            TextView close = Ui.text(ctx, "关闭", Tokens.SP_15, Ui.accentColor(ctx), true);
            close.setGravity(Gravity.CENTER);
            close.setMinHeight(Ui.dp(ctx, Tokens.HEIGHT_CONTROL));
            Tokens.pad(close, Tokens.SPACE_12, Tokens.SPACE_8, Tokens.SPACE_12, Tokens.SPACE_8);
            Ui.clickable(close, () -> {
                if (dialog != null) dialog.dismiss();
            });
            footer.addView(close);
            LinearLayout.LayoutParams flp = Ui.matchWrap();
            flp.topMargin = Tokens.space(ctx, Tokens.SPACE_8);
            col.addView(footer, flp);

            ScrollView sv = new ScrollView(ctx);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            sv.addView(col, Ui.matchWrap());

            dialog = new AlertDialog.Builder(ctx)
                    .setView(sv)
                    .create();
            dialog.setOnDismissListener(d -> {
                player.stop();
                main.removeCallbacksAndMessages(null);
            });
            dialog.show();
            try {
                if (dialog.getWindow() != null) {
                    dialog.getWindow().setBackgroundDrawableResource(R.drawable.shape_dialog);
                }
            } catch (Throwable ignored) {
            }
            present();
        }

        void setAnswerEnabled(boolean enabled) {
            setBtnEnabled(replayBtn, enabled);
            setBtnEnabled(notHeardBtn, enabled);
            setBtnEnabled(heardBtn, enabled);
        }

        static void setBtnEnabled(TextView btn, boolean enabled) {
            if (btn == null) return;
            btn.setEnabled(enabled);
            btn.setAlpha(enabled ? 1f : 0.45f);
        }

        void present() {
            if (test.isDone()) {
                showResult();
                return;
            }
            presenting = true;
            updateProgress();
            status.setText("正在播放测试音…");
            setAnswerEnabled(false);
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
                setAnswerEnabled(true);
                status.setText("刚刚播放：" + freq + " Hz · " + level + " dB HL —— 是否听到？");
            });
        }

        void answer(boolean heard) {
            if (presenting || test.isDone()) return;
            // Lock the buttons immediately: the next tone is scheduled shortly after,
            // and a double tap must not submit two answers for the same presentation.
            presenting = true;
            setAnswerEnabled(false);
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
            setAnswerEnabled(false);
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
            if (answerRow != null) answerRow.setVisibility(View.GONE);
            if (resultView != null) resultView.setVisibility(View.VISIBLE);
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
