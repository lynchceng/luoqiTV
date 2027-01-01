package com.luoqi.mobile.util;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.luoqi.mobile.R;

import java.util.List;

/**
 * 手机端全屏播放器右侧半透明选择抽屉（点播与直播共用，仅用于 ui-mobile）。
 * 替代底部弹层，横屏全屏时从右侧展开，不遮挡画面中央与底部进度/控制栏；
 * 样式对齐原 MobilePlayActivity / MobileLivePlayActivity 的 panel_menu。
 */
public final class MobilePlayerSideMenu implements MobileDanmuMatcher.ChoiceDisplayer {
    private final Activity activity;
    private final View panelMenu;
    private final View panelScrim;
    private final LinearLayout llMenuItems;
    private final TextView tvMenuTitle;
    private final Runnable onDismiss;
    private boolean showing;

    public MobilePlayerSideMenu(Activity activity, View root, Runnable onDismiss) {
        this.activity = activity;
        this.onDismiss = onDismiss;
        this.panelMenu = root.findViewById(R.id.panel_menu);
        this.panelScrim = root.findViewById(R.id.panel_scrim);
        this.llMenuItems = root.findViewById(R.id.ll_menu_items);
        this.tvMenuTitle = root.findViewById(R.id.tv_menu_title);
        ImageView ivClose = root.findViewById(R.id.iv_menu_close);
        if (panelMenu != null && panelMenu.getLayoutParams() != null) {
            int longSide = Math.max(activity.getResources().getDisplayMetrics().widthPixels,
                    activity.getResources().getDisplayMetrics().heightPixels);
            panelMenu.getLayoutParams().width = Math.min(MobileUi.dp(activity, 340), (int) (longSide * 0.42f));
        }
        if (panelScrim != null) panelScrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
            }
        });
        if (ivClose != null) ivClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
            }
        });
    }

    public boolean isShowing() {
        return showing;
    }

    @Override
    public void show(String title, List<String> items, int checked, final MobileUi.OnChoice callback) {
        if (items == null || items.isEmpty()) {
            MobileUi.toast(activity, "暂无可选项");
            return;
        }
        if (panelMenu == null || llMenuItems == null || tvMenuTitle == null || panelScrim == null) {
            MobileUi.singleChoice(activity, title, items, checked, callback);
            return;
        }
        if (checked < 0 || checked >= items.size()) checked = 0;
        llMenuItems.removeAllViews();
        tvMenuTitle.setText(title == null ? "" : title);
        tvMenuTitle.setTextSize(12f);
        for (int i = 0; i < items.size(); i++) {
            final int index = i;
            boolean selected = i == checked;
            TextView tv = new TextView(activity);
            tv.setText(items.get(i));
            tv.setTextSize(12f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setPadding(MobileUi.dp(activity, 12), 0, MobileUi.dp(activity, 12), 0);
            tv.setTextColor(selected ? 0xFF4C8DFF : 0xFFE8E8EC);
            tv.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            tv.setBackgroundResource(selected
                    ? R.drawable.mobile_bg_panel_item_selected
                    : R.drawable.mobile_bg_panel_item);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, MobileUi.dp(activity, 36));
            lp.bottomMargin = MobileUi.dp(activity, 5);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hide();
                    if (callback != null) callback.onChoice(index);
                }
            });
            llMenuItems.addView(tv);
        }
        panelScrim.setVisibility(View.VISIBLE);
        panelMenu.setVisibility(View.VISIBLE);
        showing = true;
    }

    public void hide() {
        boolean wasShowing = showing;
        showing = false;
        if (panelScrim != null) panelScrim.setVisibility(View.GONE);
        if (panelMenu != null) panelMenu.setVisibility(View.GONE);
        // 仅在面板真正处于展开状态被关闭时回调，避免重复 hide 反复重置控制栏隐藏计时
        if (wasShowing && onDismiss != null) onDismiss.run();
    }
}
