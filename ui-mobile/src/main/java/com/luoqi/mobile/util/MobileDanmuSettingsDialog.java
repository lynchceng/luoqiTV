package com.luoqi.mobile.util;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.github.tvbox.osc.util.DanmuHelper;
import com.luoqi.mobile.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 全屏播放的「弹幕设置」面板：与应用「设置-弹幕」的设置项对齐
 * （显示行数 / 滚动速度 / 透明度 / 字号比例 / 随机颜色 / 时间偏移 / 重新匹配 / 手动搜索弹幕源）。
 * 深色紧凑居中样式，横屏全屏下不遮挡播放画面。改动实时生效并写回同一批 Hawk 键。
 */
public final class MobileDanmuSettingsDialog {
    private static final int COLOR_BG = 0xF21E222B;
    private static final int COLOR_ROW = 0xFF2B303A;
    private static final int COLOR_TEXT = 0xFFE8E8EC;
    private static final int COLOR_SUB = 0xFF9AA0AC;
    private static final int COLOR_PRIMARY = 0xFF4C8DFF;

    /** 与设置页保持同一组速度档位。 */
    private static final float[] SPEED_VALUES = {4.0f, 3.0f, 2.4f, 1.8f, 1.5f, 1.0f, 0.6f};
    private static final String[] SPEED_LABELS = {"极慢", "很慢", "较慢", "慢", "适中", "快", "很快"};
    private static final float[] ALPHA_VALUES = {0.3f, 0.5f, 0.7f, 0.85f, 1.0f};
    private static final String[] ALPHA_LABELS = {"30%", "50%", "70%", "85%", "100%"};
    private static final float[] SIZE_VALUES = {0.7f, 0.8f, 1.0f, 1.2f, 1.5f, 2.0f};

    private MobileDanmuSettingsDialog() {
    }

    public static void show(final Activity activity, final MobileDanmuController controller,
                            final String vodName, final String episode) {
        if (activity == null || activity.isFinishing()) return;
        if (controller == null || controller.isDestroyed()) {
            MobileUi.toast(activity, "弹幕未加载，请先开启弹幕");
            return;
        }

        final LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = MobileUi.dp(activity, 14);
        root.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_BG);
        bg.setCornerRadius(MobileUi.dp(activity, 14));
        root.setBackgroundDrawable(bg);

        TextView title = new TextView(activity);
        title.setText("弹幕设置");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(14);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        final LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scrollLp.topMargin = MobileUi.dp(activity, 10);
        scroll.setLayoutParams(scrollLp);
        root.addView(scroll);

        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        LinearLayout.LayoutParams rootLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min(MobileUi.dp(activity, 400), (int) (screenH * 0.7f)));
        root.setLayoutParams(rootLp);

        final AlertDialog[] dialogRef = new AlertDialog[1];

        // —— 与设置页一致：显示行数 ——
        final TextView[] lineValue = new TextView[1];
        View lineRow = settingRow(activity, list, "弹幕显示行数", String.valueOf(Math.min(DanmuHelper.getMaxLine(), 8)), lineValue);
        lineRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                for (int i = 1; i <= 8; i++) items.add(String.valueOf(i));
                int checked = Math.max(1, Math.min(DanmuHelper.getMaxLine(), 8)) - 1;
                MobileUi.singleChoice(activity, "弹幕显示行数", items, checked, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        DanmuHelper.setMaxLine(which + 1);
                        lineValue[0].setText(String.valueOf(which + 1));
                        apply(activity, controller);
                    }
                });
            }
        });

        // —— 滚动速度（档位与设置页一致）——
        final TextView[] speedValue = new TextView[1];
        View speedRow = settingRow(activity, list, "弹幕滚动速度", speedLabel(DanmuHelper.getSpeed()), speedValue);
        speedRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                for (String label : SPEED_LABELS) items.add(label);
                int checked = nearest(SPEED_VALUES, DanmuHelper.getSpeed());
                MobileUi.singleChoice(activity, "弹幕滚动速度", items, checked, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        DanmuHelper.setSpeed(SPEED_VALUES[which]);
                        speedValue[0].setText(SPEED_LABELS[which]);
                        apply(activity, controller);
                    }
                });
            }
        });

        // —— 透明度 ——
        final TextView[] alphaValue = new TextView[1];
        View alphaRow = settingRow(activity, list, "弹幕透明度", alphaLabel(DanmuHelper.getAlpha()), alphaValue);
        alphaRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                for (String label : ALPHA_LABELS) items.add(label);
                int checked = nearest(ALPHA_VALUES, DanmuHelper.getAlpha());
                MobileUi.singleChoice(activity, "弹幕透明度", items, checked, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        DanmuHelper.setAlpha(ALPHA_VALUES[which]);
                        alphaValue[0].setText(ALPHA_LABELS[which]);
                        apply(activity, controller);
                    }
                });
            }
        });

        // —— 字号比例 ——
        final TextView[] sizeValue = new TextView[1];
        View sizeRow = settingRow(activity, list, "弹幕字号比例", sizeLabel(DanmuHelper.getSizeScale()), sizeValue);
        sizeRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                for (float value : SIZE_VALUES) items.add(sizeLabel(value));
                int checked = nearest(SIZE_VALUES, DanmuHelper.getSizeScale());
                MobileUi.singleChoice(activity, "弹幕字号比例", items, checked, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        DanmuHelper.setSizeScale(SIZE_VALUES[which]);
                        sizeValue[0].setText(sizeLabel(SIZE_VALUES[which]));
                        apply(activity, controller);
                    }
                });
            }
        });

        // —— 随机颜色 ——
        final TextView[] colorValue = new TextView[1];
        View colorRow = settingRow(activity, list, "弹幕随机颜色",
                DanmuHelper.useRandomColor() ? "开启" : "关闭", colorValue);
        colorRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !DanmuHelper.useRandomColor();
                DanmuHelper.setRandomColor(next);
                colorValue[0].setText(next ? "开启" : "关闭");
                apply(activity, controller);
            }
        });

        // —— 时间偏移（原「提前/归零/延后」合并为一项）——
        final TextView[] offsetValue = new TextView[1];
        View offsetRow = settingRow(activity, list, "弹幕时间偏移", offsetLabel(controller.getOffsetMs()), offsetValue);
        offsetRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                items.add("提前 0.5 秒");
                items.add("时间归零");
                items.add("延后 0.5 秒");
                MobileUi.singleChoice(activity, "弹幕时间偏移", items, 0, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        if (which == 0) controller.adjustOffset(-500);
                        else if (which == 1) controller.resetOffset();
                        else controller.adjustOffset(500);
                        offsetValue[0].setText(offsetLabel(controller.getOffsetMs()));
                        MobileUi.toast(activity, offsetLabel(controller.getOffsetMs()));
                    }
                });
            }
        });

        // —— 重新匹配弹幕（失败自动回退旧源）——
        View rematchRow = settingRow(activity, list, "重新匹配弹幕", "按片名/集数重新搜索", null);
        rematchRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss(dialogRef[0]);
                controller.rematch();
                MobileUi.toast(activity, "正在重新匹配弹幕…");
            }
        });

        // —— 手动搜索弹幕源（候选列表点选）——
        View searchRow = settingRow(activity, list, "手动搜索弹幕源", "搜索并选择弹幕源", null);
        searchRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss(dialogRef[0]);
                String name = controller.getSearchName();
                if (TextUtils.isEmpty(name)) name = vodName;
                String ep = controller.getSearchEpisode();
                if (TextUtils.isEmpty(ep)) ep = episode;
                MobileDanmuMatcher.show(activity, name, ep,
                        new MobileDanmuMatcher.Callback() {
                            @Override
                            public void onFound(String danmu) {
                                if (controller.isDestroyed()) return;
                                controller.useManualSource(danmu);
                            }
                        });
            }
        });

        AlertDialog dialog = MobileUi.centerDialog(activity, root);
        dialogRef[0] = dialog;
    }

    /** 设置项变更后实时生效：与设置页一样重载弹幕（速度/透明度/字号/行数需重载后作用于弹幕视图）。 */
    private static void apply(Activity activity, MobileDanmuController controller) {
        if (controller != null && !controller.isDestroyed()) {
            controller.applySettings(true);
        }
        MobileUi.toast(activity, "弹幕设置已生效");
    }

    private static View settingRow(Activity activity, LinearLayout parent, String label,
                                   String value, TextView[] valueRef) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(MobileUi.dp(activity, 12), 0, MobileUi.dp(activity, 12), 0);
        row.setBackgroundResource(R.drawable.mobile_bg_panel_item);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, MobileUi.dp(activity, 38));
        lp.bottomMargin = MobileUi.dp(activity, 5);
        row.setLayoutParams(lp);

        TextView name = new TextView(activity);
        name.setText(label);
        name.setTextSize(13);
        name.setTextColor(COLOR_TEXT);
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = new TextView(activity);
        val.setText(value == null ? "" : value);
        val.setTextSize(12);
        val.setTextColor(COLOR_SUB);
        row.addView(val, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView arrow = new TextView(activity);
        arrow.setText(" ›");
        arrow.setTextSize(12);
        arrow.setTextColor(COLOR_SUB);
        row.addView(arrow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (valueRef != null) valueRef[0] = val;
        parent.addView(row);
        return row;
    }

    private static String speedLabel(float speed) {
        return SPEED_LABELS[nearest(SPEED_VALUES, speed)];
    }

    private static String alphaLabel(float alpha) {
        return ALPHA_LABELS[nearest(ALPHA_VALUES, alpha)];
    }

    private static String sizeLabel(float scale) {
        if (Math.abs(scale - Math.round(scale)) < 0.01f) {
            return String.valueOf((int) Math.round(scale)) + "x";
        }
        return String.valueOf(scale) + "x";
    }

    private static String offsetLabel(int offsetMs) {
        if (offsetMs == 0) return "0.0s";
        float seconds = offsetMs / 1000f;
        return (seconds > 0 ? "+" : "") + String.format(java.util.Locale.US, "%.1f", seconds) + "s";
    }

    private static int nearest(float[] values, float target) {
        int best = 0;
        float bestDiff = Float.MAX_VALUE;
        for (int i = 0; i < values.length; i++) {
            float diff = Math.abs(values[i] - target);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = i;
            }
        }
        return best;
    }

    private static void dismiss(AlertDialog dialog) {
        try {
            if (dialog != null) dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }
}
