package com.luoqi.mobile.util;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.github.tvbox.osc.bean.Subtitle;

import java.util.List;

/**
 * 手机端「搜索在线字幕」面板：右侧抽屉样式（与全屏弹层风格一致，不遮挡画面），
 * 参考 TV 端 SearchSubtitleDialog：支持手动输入/修改关键字，结果列表点选后加载。
 * 结果在面板内原地刷新，不再弹出居中/底部弹窗。
 */
public final class MobileSubtitleSearchDialog {
    public interface OnPickListener {
        void onPick(Subtitle subtitle);
    }

    private MobileSubtitleSearchDialog() {
    }

    public static void show(final Activity activity, String defaultKeyword, final OnPickListener listener) {
        if (activity == null || activity.isFinishing() || listener == null) return;

        final AlertDialog[] dialogRef = new AlertDialog[1];
        final LinearLayout content = MobileRightPanel.create(activity, "搜索在线字幕", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileRightPanel.dismiss(dialogRef[0]);
            }
        });

        // 关键字输入 + 搜索按钮（对齐 TV 端的 subtitleSearchEt / subtitleSearchBtn）
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = MobileUi.dp(activity, 6);
        row.setLayoutParams(rowLp);
        content.addView(row);

        final EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setTextSize(12);
        input.setTextColor(MobileRightPanel.COLOR_TEXT);
        input.setHintTextColor(MobileRightPanel.COLOR_SUB);
        input.setHint("输入片名或关键字");
        input.setText(defaultKeyword == null ? "" : defaultKeyword);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        android.graphics.drawable.GradientDrawable inputBg = new android.graphics.drawable.GradientDrawable();
        inputBg.setColor(MobileRightPanel.COLOR_ROW);
        inputBg.setCornerRadius(MobileUi.dp(activity, 7));
        input.setBackgroundDrawable(inputBg);
        input.setPadding(MobileUi.dp(activity, 8), MobileUi.dp(activity, 4),
                MobileUi.dp(activity, 8), MobileUi.dp(activity, 4));
        row.addView(input, new LinearLayout.LayoutParams(
                0, MobileUi.dp(activity, 34), 1f));

        TextView searchBtn = new TextView(activity);
        searchBtn.setText("搜索");
        searchBtn.setTextSize(12);
        searchBtn.setTextColor(0xFFFFFFFF);
        searchBtn.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable btnBg = new android.graphics.drawable.GradientDrawable();
        btnBg.setColor(MobileRightPanel.COLOR_PRIMARY);
        btnBg.setCornerRadius(MobileUi.dp(activity, 7));
        searchBtn.setBackgroundDrawable(btnBg);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                MobileUi.dp(activity, 56), MobileUi.dp(activity, 34));
        btnLp.leftMargin = MobileUi.dp(activity, 6);
        searchBtn.setLayoutParams(btnLp);
        row.addView(searchBtn);

        final TextView status = new TextView(activity);
        status.setTextSize(11);
        status.setTextColor(MobileRightPanel.COLOR_SUB);
        status.setGravity(Gravity.CENTER);
        status.setVisibility(View.GONE);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.bottomMargin = MobileUi.dp(activity, 5);
        status.setLayoutParams(statusLp);
        content.addView(status);

        final LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        content.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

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
                MobileSubtitleHelper.searchByKeyword(keyword,
                        new MobileSubtitleHelper.Callback<List<Subtitle>>() {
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
                                            TextView item = MobileRightPanel.textRow(activity,
                                                    subtitle.getName() == null ? "字幕 " + (i + 1)
                                                            : subtitle.getName(),
                                                    MobileRightPanel.COLOR_TEXT, false);
                                            item.setOnClickListener(new View.OnClickListener() {
                                                @Override
                                                public void onClick(View v) {
                                                    MobileRightPanel.dismiss(dialogRef[0]);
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

        dialogRef[0] = MobileRightPanel.show(activity, MobileRightPanel.rootOf(content));
        // 打开即按默认片名自动搜索一次（与 TV 端 setSearchWord 行为一致）
        if (!TextUtils.isEmpty(defaultKeyword)) {
            main.postDelayed(searchRun[0], 120L);
        }
    }
}
