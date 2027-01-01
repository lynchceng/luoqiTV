package com.luoqi.mobile.util;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.github.tvbox.osc.bean.Subtitle;
import com.luoqi.mobile.R;

import java.util.List;

/**
 * 手机端「搜索在线字幕」弹窗（参考 TV 端 SearchSubtitleDialog）：
 * 支持手动输入/修改关键字，结果列表点选后交回给全屏控制层加载。
 * 深色紧凑居中样式，横屏全屏下不遮挡播放画面。
 */
public final class MobileSubtitleSearchDialog {
    public interface OnPickListener {
        void onPick(Subtitle subtitle);
    }

    private static final int COLOR_BG = 0xF21E222B;
    private static final int COLOR_ROW = 0xFF2B303A;
    private static final int COLOR_TEXT = 0xFFE8E8EC;
    private static final int COLOR_SUB = 0xFF9AA0AC;
    private static final int COLOR_PRIMARY = 0xFF4C8DFF;

    private MobileSubtitleSearchDialog() {
    }

    public static void show(final Activity activity, String defaultKeyword, final OnPickListener listener) {
        if (activity == null || activity.isFinishing() || listener == null) return;

        final LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = MobileUi.dp(activity, 14);
        root.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_BG);
        bg.setCornerRadius(MobileUi.dp(activity, 14));
        root.setBackgroundDrawable(bg);

        TextView title = new TextView(activity);
        title.setText("搜索在线字幕");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(14);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        // 关键字输入 + 搜索按钮（对齐 TV 端的 subtitleSearchEt / subtitleSearchBtn）
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = MobileUi.dp(activity, 10);
        row.setLayoutParams(rowLp);
        root.addView(row);

        final EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setTextSize(13);
        input.setTextColor(COLOR_TEXT);
        input.setHintTextColor(COLOR_SUB);
        input.setHint("输入片名或关键字");
        input.setText(defaultKeyword == null ? "" : defaultKeyword);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(COLOR_ROW);
        inputBg.setCornerRadius(MobileUi.dp(activity, 8));
        input.setBackgroundDrawable(inputBg);
        input.setPadding(MobileUi.dp(activity, 10), MobileUi.dp(activity, 6),
                MobileUi.dp(activity, 10), MobileUi.dp(activity, 6));
        row.addView(input, new LinearLayout.LayoutParams(0, MobileUi.dp(activity, 38), 1f));

        TextView searchBtn = new TextView(activity);
        searchBtn.setText("搜索");
        searchBtn.setTextSize(13);
        searchBtn.setTextColor(COLOR_TEXT);
        searchBtn.setGravity(Gravity.CENTER);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(COLOR_PRIMARY);
        btnBg.setCornerRadius(MobileUi.dp(activity, 8));
        searchBtn.setBackgroundDrawable(btnBg);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                MobileUi.dp(activity, 62), MobileUi.dp(activity, 38));
        btnLp.leftMargin = MobileUi.dp(activity, 8);
        searchBtn.setLayoutParams(btnLp);
        row.addView(searchBtn);

        final TextView status = new TextView(activity);
        status.setTextSize(12);
        status.setTextColor(COLOR_SUB);
        status.setGravity(Gravity.CENTER);
        status.setVisibility(View.GONE);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = MobileUi.dp(activity, 10);
        status.setLayoutParams(statusLp);
        root.addView(status);

        final ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        final LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0);
        scrollLp.weight = 1;
        scrollLp.topMargin = MobileUi.dp(activity, 10);
        scroll.setLayoutParams(scrollLp);
        root.addView(scroll);

        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        // 宽度交给 MobileUi.centerDialog 的窗口尺寸约束（MATCH_PARENT 跟随窗口），
        // 高度按屏幕短边受限，避免小屏设备溢出
        int height = Math.min(MobileUi.dp(activity, 360), (int) (screenH * 0.62f));
        LinearLayout.LayoutParams rootLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height);
        root.setLayoutParams(rootLp);

        final AlertDialog[] dialogRef = new AlertDialog[1];
        final Handler main = new Handler(Looper.getMainLooper());

        final Runnable[] searchRun = new Runnable[1];
        searchRun[0] = new Runnable() {
            @Override
            public void run() {
                final String keyword = input.getText() == null ? "" : input.getText().toString().trim();
                if (TextUtils.isEmpty(keyword)) {
                    MobileUi.toast(activity, "请输入片名或关键字");
                    return;
                }
                list.removeAllViews();
                status.setVisibility(View.VISIBLE);
                status.setText("正在搜索字幕…");
                MobileSubtitleHelper.searchByKeyword(keyword, new MobileSubtitleHelper.Callback<List<Subtitle>>() {
                    @Override
                    public void onResult(final List<Subtitle> result) {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                if (dialogRef[0] == null || !dialogRef[0].isShowing()) return;
                                status.setVisibility(View.GONE);
                                if (result == null || result.isEmpty()) {
                                    status.setVisibility(View.VISIBLE);
                                    status.setText("未找到相关字幕，可换个关键字再试");
                                    return;
                                }
                                for (int i = 0; i < result.size(); i++) {
                                    final Subtitle subtitle = result.get(i);
                                    TextView item = new TextView(activity);
                                    item.setText(subtitle.getName() == null ? "字幕 " + (i + 1) : subtitle.getName());
                                    item.setTextSize(13);
                                    item.setTextColor(COLOR_TEXT);
                                    item.setSingleLine(true);
                                    item.setEllipsize(TextUtils.TruncateAt.END);
                                    item.setGravity(Gravity.CENTER_VERTICAL);
                                    item.setPadding(MobileUi.dp(activity, 12), 0, MobileUi.dp(activity, 12), 0);
                                    item.setBackgroundResource(R.drawable.mobile_bg_panel_item);
                                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT, MobileUi.dp(activity, 38));
                                    lp.bottomMargin = MobileUi.dp(activity, 5);
                                    item.setLayoutParams(lp);
                                    item.setOnClickListener(new View.OnClickListener() {
                                        @Override
                                        public void onClick(View v) {
                                            dismiss(dialogRef[0]);
                                            listener.onPick(subtitle);
                                        }
                                    });
                                    list.addView(item);
                                }
                            }
                        });
                    }
                });
            }
        };

        searchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                searchRun[0].run();
            }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                    searchRun[0].run();
                    return true;
                }
                return false;
            }
        });

        AlertDialog dialog = MobileUi.centerDialog(activity, root);
        dialogRef[0] = dialog;
        // 打开即按默认片名自动搜索一次（与 TV 端 setSearchWord 行为一致）
        if (!TextUtils.isEmpty(defaultKeyword)) {
            main.postDelayed(searchRun[0], 120L);
        }
    }

    private static void dismiss(AlertDialog dialog) {
        try {
            if (dialog != null) dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }
}
