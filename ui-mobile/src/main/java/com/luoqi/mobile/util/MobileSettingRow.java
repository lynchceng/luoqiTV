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
        view.setTextSize(13);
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
        label.setTextSize(14);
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

    private static LinearLayout baseRow(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.mobile_bg_card);
        int pad = MobileUi.dp(context, 14);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = MobileUi.dp(context, 8);
        row.setLayoutParams(params);
        return row;
    }
}
