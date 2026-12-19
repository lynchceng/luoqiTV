package com.luoqi.mobile.util;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.luoqi.mobile.R;

/**
 * 手机端设置页行视图工厂：统一生成「标题 + 当前值 + 箭头」的深色设置行、
 * 分组标题与开关行，供 MobileSettingsFragment 代码生成全部设置项使用。
 */
public final class MobileSettingRow {
    private MobileSettingRow() {
    }

    /** 分组标题。 */
    public static View group(Context context, String title) {
        TextView view = new TextView(context);
        view.setText(title);
        view.setTextColor(context.getResources().getColor(R.color.mobile_primary));
        view.setTextSize(14);
        view.setTypeface(null, android.graphics.Typeface.BOLD);
        int pad = MobileUi.dp(context, 8);
        view.setPadding(pad, MobileUi.dp(context, 16), pad, MobileUi.dp(context, 6));
        return view;
    }

    /**
     * 普通设置行：左侧标题，右侧当前值与箭头，整行可点击。
     */
    public static View row(Context context, String title, String value, View.OnClickListener listener) {
        LinearLayout row = baseRow(context);
        TextView label = new TextView(context);
        label.setText(title);
        label.setTextColor(0xFFFFFFFF);
        label.setTextSize(15);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        if (!TextUtils.isEmpty(value)) {
            TextView valueView = new TextView(context);
            valueView.setText(value);
            valueView.setTextColor(context.getResources().getColor(R.color.mobile_text_secondary));
            valueView.setTextSize(13);
            valueView.setMaxLines(1);
            valueView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            valueView.setGravity(Gravity.END);
            LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vp.leftMargin = MobileUi.dp(context, 10);
            valueView.setMaxWidth(MobileUi.dp(context, 190));
            row.addView(valueView, vp);
            row.setTag(valueView);
        }

        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ic_mobile_settings);
        arrow.setColorFilter(context.getResources().getColor(R.color.mobile_text_hint));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(MobileUi.dp(context, 16), MobileUi.dp(context, 16));
        ap.leftMargin = MobileUi.dp(context, 6);
        arrow.setScaleType(ImageView.ScaleType.FIT_CENTER);
        row.addView(arrow, ap);

        if (listener != null) row.setOnClickListener(listener);
        return row;
    }

    /** 更新 row() 生成的设置行右侧值。 */
    public static void setValue(View row, String value) {
        if (row == null) return;
        Object tag = row.getTag();
        if (tag instanceof TextView) ((TextView) tag).setText(value == null ? "" : value);
    }

    /** 设置子页面顶部标题栏：返回按钮 + 标题 + 副标题。 */
    public static View header(Context context, String title, String subtitle, View.OnClickListener back) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(MobileUi.dp(context, 2), MobileUi.dp(context, 6),
                MobileUi.dp(context, 2), MobileUi.dp(context, 14));

        ImageView backView = new ImageView(context);
        backView.setImageResource(R.drawable.ic_mobile_back);
        backView.setColorFilter(context.getResources().getColor(R.color.mobile_primary));
        int backSize = MobileUi.dp(context, 42);
        backView.setLayoutParams(new LinearLayout.LayoutParams(backSize, backSize));
        backView.setPadding(MobileUi.dp(context, 8), MobileUi.dp(context, 8),
                MobileUi.dp(context, 8), MobileUi.dp(context, 8));
        if (back != null) backView.setOnClickListener(back);
        header.addView(backView);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextColor(context.getResources().getColor(R.color.mobile_text_primary));
        titleView.setTextSize(19);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        texts.addView(titleView);

        if (!TextUtils.isEmpty(subtitle)) {
            TextView subView = new TextView(context);
            subView.setText(subtitle);
            subView.setTextColor(context.getResources().getColor(R.color.mobile_text_hint));
            subView.setTextSize(12);
            texts.addView(subView);
        }
        header.addView(texts);
        return header;
    }

    /** 设置主页模块卡片：图标 + 标题 + 描述 + 右箭头。 */
    public static View moduleCard(Context context, int iconRes, String title, String desc,
                                  View.OnClickListener listener) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(R.drawable.mobile_bg_module_card);
        int pad = MobileUi.dp(context, 14);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = MobileUi.dp(context, 10);
        card.setLayoutParams(params);

        ImageView icon = new ImageView(context);
        icon.setImageResource(iconRes);
        icon.setColorFilter(context.getResources().getColor(R.color.mobile_primary));
        int iconSize = MobileUi.dp(context, 22);
        icon.setLayoutParams(new LinearLayout.LayoutParams(iconSize, iconSize));
        card.addView(icon);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        textParams.leftMargin = MobileUi.dp(context, 12);
        texts.setLayoutParams(textParams);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextColor(context.getResources().getColor(R.color.mobile_text_primary));
        titleView.setTextSize(15);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        texts.addView(titleView);

        if (!TextUtils.isEmpty(desc)) {
            TextView descView = new TextView(context);
            descView.setText(desc);
            descView.setTextColor(context.getResources().getColor(R.color.mobile_text_hint));
            descView.setTextSize(12);
            texts.addView(descView);
        }
        card.addView(texts);

        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ic_mobile_chevron_right);
        arrow.setColorFilter(context.getResources().getColor(R.color.mobile_text_hint));
        arrow.setLayoutParams(new LinearLayout.LayoutParams(
                MobileUi.dp(context, 16), MobileUi.dp(context, 16)));
        card.addView(arrow);

        if (listener != null) card.setOnClickListener(listener);
        return card;
    }

    private static LinearLayout baseRow(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.mobile_bg_card);
        int pad = MobileUi.dp(context, 12);
        row.setPadding(pad, pad, pad, pad);
        row.setMinimumHeight(MobileUi.dp(context, 52));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = MobileUi.dp(context, 8);
        row.setLayoutParams(params);
        return row;
    }
}
