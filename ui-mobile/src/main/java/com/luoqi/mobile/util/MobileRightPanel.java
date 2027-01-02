package com.luoqi.mobile.util;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.luoqi.mobile.R;

/**
 * 手机端「右侧抽屉」同款面板骨架（仅 ui-mobile）：
 * 与全屏播放器的 panel_menu / MobilePlayerSideMenu 保持同一视觉语言——
 * 右端半透明深色面板、顶部「标题 + 关闭」、内容行 36dp 圆角条目、左缘 18dp 圆角。
 * 弹幕设置 / 本地字幕浏览 / 在线字幕搜索等复杂抽屉统一复用此骨架，
 * 不再使用居中弹窗或底部弹层，保证全屏下所有弹层风格一致、不遮挡画面。
 */
public final class MobileRightPanel {
    public static final int COLOR_TEXT = 0xFFE8E8EC;
    public static final int COLOR_SUB = 0xFF9AA0AC;
    public static final int COLOR_PRIMARY = 0xFF4C8DFF;
    public static final int COLOR_ROW = 0xFF2B303A;
    public static final int COLOR_DIR = 0xFFE8B45A;

    private MobileRightPanel() {
    }

    /**
     * 创建面板骨架：返回内容容器（已置于 ScrollView 内），调用方向其中添加行；
     * 随后把 root 交给 {@link #show} 展示。onClose 在点击右上角关闭时回调。
     */
    public static LinearLayout create(Activity activity, String title, View.OnClickListener onClose) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.mobile_bg_panel_right);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(MobileUi.dp(activity, 12), MobileUi.dp(activity, 8), MobileUi.dp(activity, 6), 0);
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(title == null ? "" : title);
        tvTitle.setTextSize(12);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        tvTitle.setTextColor(0xFFFFFFFF);
        header.addView(tvTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView close = new ImageView(activity);
        close.setImageResource(R.drawable.ic_mobile_close);
        close.setContentDescription("关闭");
        close.setPadding(MobileUi.dp(activity, 8), MobileUi.dp(activity, 8),
                MobileUi.dp(activity, 8), MobileUi.dp(activity, 8));
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                MobileUi.dp(activity, 34), MobileUi.dp(activity, 34));
        close.setLayoutParams(closeLp);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onClose != null) onClose.onClick(v);
            }
        });
        header.addView(close);

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(MobileUi.dp(activity, 10), MobileUi.dp(activity, 2),
                MobileUi.dp(activity, 10), MobileUi.dp(activity, 10));
        scroll.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scrollLp.topMargin = MobileUi.dp(activity, 4);
        root.addView(scroll, scrollLp);
        return content;
    }

    /** 由内容容器向上找到面板 root（第一个带抽屉底色的祖先视图）。 */
    public static View rootOf(View content) {
        View p = content;
        while (p != null && p.getBackground() == null) {
            android.view.ViewParent parent = p.getParent();
            p = parent instanceof View ? (View) parent : null;
        }
        return p != null ? p : content;
    }

    /** 以右侧抽屉尺寸（330dp / 长边 42%）展示面板，窗口背景透明、由 root 自带抽屉底色。 */
    public static AlertDialog show(final Activity activity, final View content) {
        if (activity == null || activity.isFinishing() || content == null) return null;
        try {
            android.content.Context themed = new android.view.ContextThemeWrapper(activity, R.style.MobileTheme_Dialog);
            AlertDialog dialog = new AlertDialog.Builder(themed)
                    .setView(content, 0, 0, 0, 0)
                    .create();
            dialog.setCanceledOnTouchOutside(true);
            dialog.show();
            try {
                Window window = dialog.getWindow();
                if (window != null) {
                    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    window.setGravity(Gravity.END);
                    int longSide = Math.max(activity.getResources().getDisplayMetrics().widthPixels,
                            activity.getResources().getDisplayMetrics().heightPixels);
                    int width = Math.min(MobileUi.dp(activity, 330), (int) (longSide * 0.42f));
                    window.setLayout(width, WindowManager.LayoutParams.MATCH_PARENT);
                    window.setDimAmount(0.45f);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        WindowManager.LayoutParams lp = window.getAttributes();
                        lp.layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                        window.setAttributes(lp);
                    }
                }
            } catch (Throwable ignored) {
            }
            try {
                content.setLayoutParams(new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            } catch (Throwable ignored) {
            }
            return dialog;
        } catch (Throwable t) {
            MobileUi.toast(activity, "无法弹出面板，请重试");
            return null;
        }
    }

    public static void dismiss(AlertDialog dialog) {
        try {
            if (dialog != null) dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }

    /** 与抽屉条目同款的整行文本（36dp 圆角底，选中态用高亮底色）。 */
    public static TextView textRow(Activity activity, String text, int color, boolean selected) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTextColor(color);
        tv.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        tv.setSingleLine(true);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(MobileUi.dp(activity, 12), 0, MobileUi.dp(activity, 12), 0);
        tv.setBackgroundResource(selected ? R.drawable.mobile_bg_panel_item_selected
                : R.drawable.mobile_bg_panel_item);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, MobileUi.dp(activity, 36));
        lp.bottomMargin = MobileUi.dp(activity, 5);
        tv.setLayoutParams(lp);
        return tv;
    }

    /** 「标签 + 当前值 + 箭头」设置行（与抽屉条目同款尺寸与底色）。 */
    public static LinearLayout valueRow(Activity activity, String label, String value, int valueColor) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(MobileUi.dp(activity, 12), 0, MobileUi.dp(activity, 12), 0);
        row.setBackgroundResource(R.drawable.mobile_bg_panel_item);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, MobileUi.dp(activity, 36));
        lp.bottomMargin = MobileUi.dp(activity, 5);
        row.setLayoutParams(lp);

        TextView name = new TextView(activity);
        name.setText(label);
        name.setTextSize(12);
        name.setTextColor(COLOR_TEXT);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null && value.length() > 0) {
            TextView val = new TextView(activity);
            val.setText(value);
            val.setTextSize(11);
            val.setTextColor(valueColor);
            row.addView(val, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        TextView arrow = new TextView(activity);
        arrow.setText("›");
        arrow.setTextSize(12);
        arrow.setTextColor(COLOR_SUB);
        arrow.setPadding(MobileUi.dp(activity, 6), 0, 0, 0);
        row.addView(arrow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }
}
