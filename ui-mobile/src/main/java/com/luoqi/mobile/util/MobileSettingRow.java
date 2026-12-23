package com.luoqi.mobile.util;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import com.luoqi.mobile.R;

/**
 * 手机端设置页行视图工厂（浅色卡片风格，参考 iOS 设置页）：
 * 统一生成「标题 + 当前值 + 箭头」的设置行、分组标题、Switch 开关行与子页标题栏。
 * 仅用于 ui-mobile 设置页，不影响 TV 端与手机端其他深色页面。
 */
public final class MobileSettingRow {
    private MobileSettingRow() {
    }

    /** 分组标题（卡片外、灰色小字）。 */
    public static View group(Context context, String title) {
        TextView view = new TextView(context);
        view.setText(title);
        view.setTextColor(context.getResources().getColor(R.color.setting_group_title));
        view.setTextSize(11);
        view.setTypeface(null, Typeface.BOLD);
        int pad = MobileUi.dp(context, 4);
        view.setPadding(MobileUi.dp(context, 12), MobileUi.dp(context, 9), pad, MobileUi.dp(context, 4));
        return view;
    }

    /**
     * 普通设置行：左侧标题，右侧当前值与箭头，整行可点击。
     */
    public static View row(Context context, String title, String value, View.OnClickListener listener) {
        LinearLayout row = baseRow(context);
        TextView label = new TextView(context);
        label.setText(title);
        label.setTextColor(context.getResources().getColor(R.color.setting_text_primary));
        label.setTextSize(13);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        if (!TextUtils.isEmpty(value)) {
            TextView valueView = new TextView(context);
            valueView.setText(value);
            valueView.setTextColor(context.getResources().getColor(R.color.setting_text_secondary));
            valueView.setTextSize(12);
            valueView.setMaxLines(1);
            valueView.setEllipsize(TextUtils.TruncateAt.END);
            valueView.setGravity(Gravity.END);
            LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vp.leftMargin = MobileUi.dp(context, 8);
            valueView.setMaxWidth(MobileUi.dp(context, 150));
            row.addView(valueView, vp);
            row.setTag(valueView);
        }

        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ic_mobile_chevron_right);
        arrow.setColorFilter(context.getResources().getColor(R.color.setting_arrow));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(MobileUi.dp(context, 14), MobileUi.dp(context, 14));
        ap.leftMargin = MobileUi.dp(context, 4);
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

    /**
     * Switch 开关行：左侧标题，右侧原生 Switch。整行点击切换。
     * onToggle 在无参回调中被调用，调用方自行读取/写入当前开关状态。
     */
    public static View switchRow(Context context, String title, boolean checked, final Runnable onToggle) {
        LinearLayout row = baseRow(context);
        TextView label = new TextView(context);
        label.setText(title);
        label.setTextColor(context.getResources().getColor(R.color.setting_text_primary));
        label.setTextSize(13);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        final Switch sw = new Switch(context);
        sw.setChecked(checked);
        sw.setThumbResource(R.drawable.setting_switch_thumb);
        sw.setTrackResource(R.drawable.setting_switch_track);
        sw.setClickable(false);
        sw.setFocusable(false);
        sw.setSoundEffectsEnabled(false);
        sw.setTag(Boolean.valueOf(checked));
        row.addView(sw, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setTag(sw);

        if (onToggle != null) {
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean next = !sw.isChecked();
                    sw.setChecked(next);
                    sw.setTag(Boolean.valueOf(next));
                    onToggle.run();
                }
            });
        }
        return row;
    }

    /** 设置子页面顶部标题栏：居中标题 + 左侧返回箭头。 */
    public static View header(Context context, String title, View.OnClickListener back) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(MobileUi.dp(context, 44));
        header.setPadding(MobileUi.dp(context, 4), MobileUi.dp(context, 4),
                MobileUi.dp(context, 4), MobileUi.dp(context, 4));

        ImageView backView = new ImageView(context);
        backView.setImageResource(R.drawable.ic_mobile_back);
        backView.setColorFilter(context.getResources().getColor(R.color.setting_text_primary));
        int backSize = MobileUi.dp(context, 40);
        backView.setLayoutParams(new LinearLayout.LayoutParams(backSize, backSize));
        backView.setPadding(MobileUi.dp(context, 10), MobileUi.dp(context, 10),
                MobileUi.dp(context, 10), MobileUi.dp(context, 10));
        if (back != null) backView.setOnClickListener(back);
        header.addView(backView);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextColor(context.getResources().getColor(R.color.setting_text_primary));
        titleView.setTextSize(15);
        titleView.setTypeface(null, Typeface.BOLD);
        titleView.setGravity(Gravity.CENTER);
        titleView.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        header.addView(titleView);

        // 右侧占位，保证标题水平居中
        ImageView spacer = new ImageView(context);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(backSize, backSize));
        header.addView(spacer);
        return header;
    }

    /** 设置主页模块卡片：标题 + 描述 + 右箭头（浅色卡片）。 */
    public static View moduleCard(Context context, String title, String desc,
                                  View.OnClickListener listener) {
        LinearLayout card = baseRow(context);
        int pad = MobileUi.dp(context, 13);
        card.setPadding(pad, MobileUi.dp(context, 8), pad, MobileUi.dp(context, 8));
        card.setMinimumHeight(MobileUi.dp(context, 44));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextColor(context.getResources().getColor(R.color.setting_text_primary));
        titleView.setTextSize(14);
        titleView.setTypeface(null, Typeface.BOLD);
        texts.addView(titleView);

        if (!TextUtils.isEmpty(desc)) {
            TextView descView = new TextView(context);
            descView.setText(desc);
            descView.setTextColor(context.getResources().getColor(R.color.setting_text_secondary));
            descView.setTextSize(10.5f);
            descView.setPadding(0, MobileUi.dp(context, 2), 0, 0);
            texts.addView(descView);
        }
        card.addView(texts);

        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ic_mobile_chevron_right);
        arrow.setColorFilter(context.getResources().getColor(R.color.setting_arrow));
        arrow.setLayoutParams(new LinearLayout.LayoutParams(
                MobileUi.dp(context, 15), MobileUi.dp(context, 15)));
        card.addView(arrow);

        if (listener != null) card.setOnClickListener(listener);
        return card;
    }

    private static LinearLayout baseRow(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.setting_bg_card);
        int pad = MobileUi.dp(context, 12);
        row.setPadding(pad, MobileUi.dp(context, 7), pad, MobileUi.dp(context, 7));
        row.setMinimumHeight(MobileUi.dp(context, 36));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = MobileUi.dp(context, 4);
        row.setLayoutParams(params);
        return row;
    }
}
