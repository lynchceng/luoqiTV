package com.luoqi.mobile.util;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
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
 *
 * 关键：全屏下直接把面板挂进 MobileFullscreenHost 的 overlayRoot（与 panel_menu 同一层），
 * 不再另起 AlertDialog 窗口。单 Activity 沉浸全屏下额外弹独立 Window 会改变窗口焦点、
 * 刘海/系统栏与方向配置，导致宿主全屏收起重载（表现为「点一下刷新了 App」）；
 * 挂进 overlayRoot 后既不产生新窗口，也天然与现有抽屉风格、层级完全一致。
 */
public final class MobileRightPanel {
    public static final int COLOR_TEXT = 0xFFE8E8EC;
    public static final int COLOR_SUB = 0xFF9AA0AC;
    public static final int COLOR_PRIMARY = 0xFF4C8DFF;
    public static final int COLOR_ROW = 0xFF2B303A;
    public static final int COLOR_DIR = 0xFFE8B45A;

    private static Handle currentOverlay;

    private MobileRightPanel() {
    }

    /** 面板句柄：兼容全屏内嵌与独立窗口两种承载方式。 */
    public static final class Handle {
        private AlertDialog dialog;
        private View scrim;
        private View panel;
        private ViewGroup overlay;

        public boolean isShowing() {
            if (dialog != null) return dialog.isShowing();
            return panel != null && panel.getParent() != null;
        }
    }

    /** 仅用于区分面板 root 与内容容器，便于 rootOf 精确定位抽屉根视图。 */
    private static final class PanelRoot extends LinearLayout {
        PanelRoot(Activity activity) {
            super(activity);
        }
    }

    /**
     * 创建面板骨架：返回内容容器（已置于 ScrollView 内），调用方向其中添加行；
     * 随后把 root 交给 {@link #show} 展示。onClose 在点击右上角关闭时回调。
     */
    public static LinearLayout create(Activity activity, String title, View.OnClickListener onClose) {
        PanelRoot root = new PanelRoot(activity);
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
        close.setLayoutParams(new LinearLayout.LayoutParams(
                MobileUi.dp(activity, 34), MobileUi.dp(activity, 34)));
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

    /** 由内容容器向上找到面板 root。 */
    public static View rootOf(View content) {
        View p = content;
        while (p != null && !(p instanceof PanelRoot)) {
            android.view.ViewParent parent = p.getParent();
            p = parent instanceof View ? (View) parent : null;
        }
        return p != null ? p : content;
    }

    /** 展示右侧抽屉：全屏时内嵌 overlayRoot，非全屏时沿用已验证的 MobileUi.rightPanel。 */
    public static Handle show(Activity activity, View panel) {
        if (activity == null || activity.isFinishing() || panel == null) return null;
        Handle handle = new Handle();
        MobileFullscreenHost host = MobileFullscreenHost.peek(activity);
        if (host != null && host.isFullscreen()) {
            dismiss(currentOverlay);
            final ViewGroup overlay = host.getOverlayRoot();
            final View scrim = new View(activity);
            scrim.setBackgroundColor(0x1A000000);
            scrim.setClickable(true);
            scrim.setFocusable(true);
            scrim.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismiss(handle);
                }
            });
            try {
                overlay.addView(scrim, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                int longSide = Math.max(activity.getResources().getDisplayMetrics().widthPixels,
                        activity.getResources().getDisplayMetrics().heightPixels);
                int width = Math.min(MobileUi.dp(activity, 330), (int) (longSide * 0.42f));
                overlay.addView(panel, new FrameLayout.LayoutParams(width,
                        ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
            } catch (Throwable t) {
                try {
                    overlay.removeView(scrim);
                } catch (Throwable ignored) {
                }
                return null;
            }
            handle.scrim = scrim;
            handle.panel = panel;
            handle.overlay = overlay;
            currentOverlay = handle;
            return handle;
        }
        handle.dialog = MobileUi.rightPanel(activity, panel);
        return handle;
    }

    public static void dismiss(Handle handle) {
        if (handle == null) return;
        if (handle.dialog != null) {
            try {
                handle.dialog.dismiss();
            } catch (Throwable ignored) {
            }
            handle.dialog = null;
        }
        if (handle.overlay != null) {
            try {
                if (handle.scrim != null) handle.overlay.removeView(handle.scrim);
            } catch (Throwable ignored) {
            }
            try {
                if (handle.panel != null) handle.overlay.removeView(handle.panel);
            } catch (Throwable ignored) {
            }
        }
        handle.overlay = null;
        handle.panel = null;
        handle.scrim = null;
        if (currentOverlay == handle) currentOverlay = null;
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
