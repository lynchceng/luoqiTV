package com.luoqi.mobile.util;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import com.luoqi.mobile.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端设置页组件工厂（inset-grouped 卡片风格，参考 iOS Settings / Material 3）：
 * 大标题、分组标题（可带「恢复默认」）、分组卡片（行内分隔线 + 圆角 + 按压反馈）、
 * 标准设置行 / 开关行 / 危险行、模块卡片、状态摘要卡、搜索入口与子页导航栏。
 * 仅用于 ui-mobile 设置页，不影响 TV 端与其他手机端页面。
 */
public final class MobileSettingRow {
    private static final float CARD_RADIUS_DP = 16f;

    private MobileSettingRow() {
    }

    /* ---------------- 分组标题与卡片 ---------------- */

    /** 分组标题（卡片外、灰色 13sp）。 */
    public static View group(Context context, String title) {
        return group(context, title, null, null);
    }

    /** 分组标题，右侧可带一个文字操作（例如「恢复默认」）。 */
    public static View group(Context context, String title, String action, View.OnClickListener onAction) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(MobileUi.dp(context, 32));
        row.setPadding(MobileUi.dp(context, 16), MobileUi.dp(context, 18),
                MobileUi.dp(context, 12), MobileUi.dp(context, 6));

        TextView label = new TextView(context);
        label.setText(title);
        label.setTextColor(color(context, R.color.setting_group_title));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        if (!TextUtils.isEmpty(action) && onAction != null) {
            TextView actionView = new TextView(context);
            actionView.setText(action);
            actionView.setTextColor(color(context, R.color.mobile_primary));
            actionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            actionView.setPadding(MobileUi.dp(context, 10), MobileUi.dp(context, 6),
                    MobileUi.dp(context, 6), MobileUi.dp(context, 6));
            actionView.setOnClickListener(onAction);
            row.addView(actionView);
        }
        return row;
    }

    /** 分组卡片容器：16dp 圆角、白/深色卡片底，行直接加进该容器。 */
    public static LinearLayout card(Context context) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.setting_bg_card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = MobileUi.dp(context, 16);
        lp.rightMargin = MobileUi.dp(context, 16);
        lp.bottomMargin = MobileUi.dp(context, 4);
        card.setLayoutParams(lp);
        return card;
    }

    /** 组内行分隔线（左缩进 16dp，与文字起始位置对齐）。 */
    public static View divider(Context context) {
        View line = new View(context);
        line.setBackgroundColor(color(context, R.color.setting_divider));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, MobileUi.dp(context, 0.5f)));
        lp.leftMargin = MobileUi.dp(context, 16);
        line.setLayoutParams(lp);
        return line;
    }

    /**
     * 按行在卡片中的位置重算圆角与按压态背景：
     * 首行圆上角、末行圆下角、单行四角全圆，中间行直角；按压反馈使用 setting_row_pressed。
     */
    public static void applyCardStyle(LinearLayout card) {
        if (card == null) return;
        List<View> rows = new ArrayList<>();
        for (int i = 0; i < card.getChildCount(); i++) {
            View child = card.getChildAt(i);
            if (child != null && child.getTag(R.id.mobile_row_title) != null) {
                rows.add(child);
            }
        }
        int count = rows.size();
        for (int i = 0; i < count; i++) {
            View row = rows.get(i);
            boolean first = i == 0;
            boolean last = i == count - 1;
            Context ctx = row.getContext();
            float radius = MobileUi.dp(ctx, CARD_RADIUS_DP);
            float[] radii = new float[]{
                    first ? radius : 0f, first ? radius : 0f,
                    last ? radius : 0f, last ? radius : 0f,
                    last ? radius : 0f, last ? radius : 0f,
                    first ? radius : 0f, first ? radius : 0f
            };
            row.setBackgroundDrawable(rowBackground(ctx, radii));
        }
    }

    private static StateListDrawable rowBackground(Context context, float[] radii) {
        StateListDrawable selector = new StateListDrawable();
        GradientDrawable pressed = new GradientDrawable();
        pressed.setShape(GradientDrawable.RECTANGLE);
        pressed.setColor(color(context, R.color.setting_row_pressed));
        pressed.setCornerRadii(radii);
        selector.addState(new int[]{android.R.attr.state_pressed}, pressed);

        GradientDrawable normal = new GradientDrawable();
        normal.setShape(GradientDrawable.RECTANGLE);
        normal.setColor(Color.TRANSPARENT);
        normal.setCornerRadii(radii);
        selector.addState(new int[]{}, normal);
        return selector;
    }

    /* ---------------- 标准设置行 ---------------- */

    /** 普通设置行：左侧标题，右侧当前值与箭头，整行可点击，长按可复制当前值。 */
    public static View row(Context context, String title, String value, View.OnClickListener listener) {
        return row(context, title, value, false, listener);
    }

    /** 危险操作行：标题/箭头使用警示红色。 */
    public static View row(Context context, String title, String value, boolean danger,
                           View.OnClickListener listener) {
        LinearLayout row = baseRow(context);
        row.setTag(R.id.mobile_row_title, title == null ? "" : title);

        int textColor = color(context, danger ? R.color.setting_danger : R.color.setting_text_primary);
        int arrowColor = color(context, danger ? R.color.setting_danger : R.color.setting_arrow);
        boolean longValue = isLongValue(value) || (TextUtils.isEmpty(value) && isLongFieldTitle(title));

        if (longValue) {
            // 长地址/路径：标题与值上下排列，值允许两行，避免 150dp 硬截断
            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            TextView label = new TextView(context);
            label.setText(title);
            label.setTextColor(textColor);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(label);

            TextView valueView = new TextView(context);
            valueView.setText(value == null ? "" : value);
            valueView.setTextColor(color(context, R.color.setting_text_secondary));
            valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            valueView.setMaxLines(2);
            valueView.setEllipsize(TextUtils.TruncateAt.END);
            valueView.setLineSpacing(MobileUi.dp(context, 1), 1f);
            if (TextUtils.isEmpty(value)) valueView.setVisibility(View.GONE);
            LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vp.topMargin = MobileUi.dp(context, 3);
            texts.addView(valueView, vp);
            row.addView(texts);
            row.setTag(valueView);
            attachCopyOnLongClick(row, valueView);
        } else {
            TextView label = new TextView(context);
            label.setText(title);
            label.setTextColor(textColor);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            if (!TextUtils.isEmpty(value)) {
                TextView valueView = new TextView(context);
                valueView.setText(value);
                valueView.setTextColor(color(context, R.color.setting_text_secondary));
                valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                valueView.setMaxLines(1);
                valueView.setEllipsize(TextUtils.TruncateAt.END);
                valueView.setGravity(Gravity.END);
                LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                vp.leftMargin = MobileUi.dp(context, 10);
                valueView.setMaxWidth(MobileUi.dp(context, 180));
                row.addView(valueView, vp);
                row.setTag(valueView);
                attachCopyOnLongClick(row, valueView);
            }
        }

        if (listener != null) {
            addArrow(context, row, arrowColor, 16);
            row.setOnClickListener(listener);
        }
        return row;
    }

    /** 更新 row()/switchRow() 生成的设置行右侧值（空值时隐藏值文本）。 */
    public static void setValue(View row, String value) {
        if (row == null) return;
        Object tag = row.getTag();
        if (tag instanceof TextView) {
            TextView tv = (TextView) tag;
            tv.setText(value == null ? "" : value);
            tv.setVisibility(TextUtils.isEmpty(value) ? View.GONE : View.VISIBLE);
        }
    }

    /** 开关行：左侧标题，右侧自定义 Switch，整行点击切换。 */
    public static View switchRow(Context context, String title, boolean checked, final Runnable onToggle) {
        return switchRow(context, title, null, checked, onToggle);
    }

    /** 开关行（可带副标题说明）。 */
    public static View switchRow(Context context, String title, String subtitle, boolean checked,
                                 final Runnable onToggle) {
        LinearLayout row = baseRow(context);
        row.setTag(R.id.mobile_row_title, title == null ? "" : title);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView label = new TextView(context);
        label.setText(title);
        label.setTextColor(color(context, R.color.setting_text_primary));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        texts.addView(label);

        if (!TextUtils.isEmpty(subtitle)) {
            TextView sub = new TextView(context);
            sub.setText(subtitle);
            sub.setTextColor(color(context, R.color.setting_text_secondary));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sp.topMargin = MobileUi.dp(context, 2);
            texts.addView(sub, sp);
        }
        row.addView(texts);

        final Switch sw = new Switch(context);
        sw.setChecked(checked);
        sw.setThumbResource(R.drawable.setting_switch_thumb);
        sw.setTrackResource(R.drawable.setting_switch_track);
        sw.setClickable(false);
        sw.setFocusable(false);
        sw.setSoundEffectsEnabled(false);
        sw.setContentDescription(title);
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

    /* ---------------- 一级页组件 ---------------- */

    /** 模块卡片：左侧图标 + 标题/描述 + 右侧箭头。 */
    public static View moduleCard(Context context, String title, String desc,
                                  View.OnClickListener listener) {
        return moduleCard(context, R.drawable.ic_mobile_settings, title, desc, listener);
    }

    /** 模块卡片（指定图标）。 */
    public static View moduleCard(Context context, int iconRes, String title, String desc,
                                  View.OnClickListener listener) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(R.drawable.setting_bg_card_clickable);
        card.setMinimumHeight(MobileUi.dp(context, 76));
        card.setPadding(MobileUi.dp(context, 16), MobileUi.dp(context, 14),
                MobileUi.dp(context, 16), MobileUi.dp(context, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = MobileUi.dp(context, 16);
        lp.rightMargin = MobileUi.dp(context, 16);
        lp.bottomMargin = MobileUi.dp(context, 12);
        card.setLayoutParams(lp);
        card.setTag(R.id.mobile_row_title, title == null ? "" : title);

        card.addView(iconBox(context, iconRes));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tp.leftMargin = MobileUi.dp(context, 12);
        texts.setLayoutParams(tp);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextColor(color(context, R.color.setting_text_primary));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(titleView);

        if (!TextUtils.isEmpty(desc)) {
            TextView descView = new TextView(context);
            descView.setText(desc);
            descView.setTextColor(color(context, R.color.setting_text_secondary));
            descView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            descView.setMaxLines(2);
            descView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dp.topMargin = MobileUi.dp(context, 3);
            texts.addView(descView, dp);
        }
        card.addView(texts);

        addArrow(context, card, color(context, R.color.setting_arrow), 18);
        if (listener != null) card.setOnClickListener(listener);
        return card;
    }

    /** 一级页状态摘要卡：当前接口 + 首页站点/版本，点击直达接口管理。 */
    public static View statusCard(Context context, String label, String value, String sub,
                                  View.OnClickListener listener) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(R.drawable.setting_bg_status_card);
        card.setMinimumHeight(MobileUi.dp(context, 76));
        card.setPadding(MobileUi.dp(context, 16), MobileUi.dp(context, 14),
                MobileUi.dp(context, 16), MobileUi.dp(context, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = MobileUi.dp(context, 16);
        lp.rightMargin = MobileUi.dp(context, 16);
        lp.bottomMargin = MobileUi.dp(context, 12);
        card.setLayoutParams(lp);

        card.addView(iconBox(context, R.drawable.ic_mobile_tune));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tp.leftMargin = MobileUi.dp(context, 12);
        texts.setLayoutParams(tp);

        TextView labelView = new TextView(context);
        labelView.setText(label);
        labelView.setTextColor(color(context, R.color.setting_text_secondary));
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        texts.addView(labelView);

        TextView valueView = new TextView(context);
        valueView.setText(TextUtils.isEmpty(value) ? "未配置" : value);
        valueView.setTextColor(color(context, R.color.setting_text_primary));
        valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        valueView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        valueView.setMaxLines(1);
        valueView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.topMargin = MobileUi.dp(context, 2);
        texts.addView(valueView, vp);

        if (!TextUtils.isEmpty(sub)) {
            TextView subView = new TextView(context);
            subView.setText(sub);
            subView.setTextColor(color(context, R.color.setting_text_secondary));
            subView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            subView.setMaxLines(1);
            subView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sp.topMargin = MobileUi.dp(context, 2);
            texts.addView(subView, sp);
        }
        card.addView(texts);

        addArrow(context, card, color(context, R.color.setting_arrow), 18);
        if (listener != null) card.setOnClickListener(listener);
        return card;
    }

    /** 设置项搜索入口（一级页）。 */
    public static View searchEntry(Context context, String hint, View.OnClickListener listener) {
        LinearLayout entry = new LinearLayout(context);
        entry.setOrientation(LinearLayout.HORIZONTAL);
        entry.setGravity(Gravity.CENTER_VERTICAL);
        entry.setBackgroundResource(R.drawable.setting_bg_search_entry);
        entry.setMinimumHeight(MobileUi.dp(context, 44));
        entry.setPadding(MobileUi.dp(context, 12), 0, MobileUi.dp(context, 12), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, MobileUi.dp(context, 44));
        lp.leftMargin = MobileUi.dp(context, 16);
        lp.rightMargin = MobileUi.dp(context, 16);
        lp.bottomMargin = MobileUi.dp(context, 14);
        entry.setLayoutParams(lp);

        ImageView icon = new ImageView(context);
        icon.setImageResource(R.drawable.ic_mobile_search);
        icon.setColorFilter(color(context, R.color.setting_text_secondary));
        entry.addView(icon, new LinearLayout.LayoutParams(MobileUi.dp(context, 20), MobileUi.dp(context, 20)));

        TextView text = new TextView(context);
        text.setText(hint);
        text.setTextColor(color(context, R.color.setting_text_secondary));
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.leftMargin = MobileUi.dp(context, 8);
        entry.addView(text, tp);

        if (listener != null) entry.setOnClickListener(listener);
        return entry;
    }

    /* ---------------- 二级页导航栏 ---------------- */

    /** 二级页导航栏：返回箭头（44dp 热区）+ 居中 17sp 标题 + 底部细分割线。 */
    public static View header(Context context, String title, View.OnClickListener back) {
        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setMinimumHeight(MobileUi.dp(context, 56));
        bar.setPadding(MobileUi.dp(context, 4), 0, MobileUi.dp(context, 4), 0);
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, MobileUi.dp(context, 56)));

        ImageView backView = new ImageView(context);
        backView.setImageResource(R.drawable.ic_mobile_back);
        backView.setColorFilter(color(context, R.color.setting_text_primary));
        backView.setContentDescription("返回");
        backView.setPadding(MobileUi.dp(context, 11), MobileUi.dp(context, 11),
                MobileUi.dp(context, 11), MobileUi.dp(context, 11));
        backView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        backView.setLayoutParams(new LinearLayout.LayoutParams(MobileUi.dp(context, 44), MobileUi.dp(context, 44)));
        applySelectableBackground(context, backView);
        if (back != null) backView.setOnClickListener(back);
        bar.addView(backView);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextColor(color(context, R.color.setting_text_primary));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleView.setGravity(Gravity.CENTER);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(titleView);

        // 右侧占位，保证标题水平居中
        View spacer = new View(context);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(MobileUi.dp(context, 44), MobileUi.dp(context, 44)));
        bar.addView(spacer);
        wrapper.addView(bar);

        View line = new View(context);
        line.setBackgroundColor(color(context, R.color.setting_divider));
        line.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, MobileUi.dp(context, 0.5f))));
        wrapper.addView(line);
        return wrapper;
    }

    /* ---------------- 内部工具 ---------------- */

    private static LinearLayout baseRow(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(MobileUi.dp(context, 54));
        row.setPadding(MobileUi.dp(context, 16), MobileUi.dp(context, 12),
                MobileUi.dp(context, 16), MobileUi.dp(context, 12));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private static LinearLayout iconBox(Context context, int iconRes) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundResource(R.drawable.setting_bg_icon);
        box.setLayoutParams(new LinearLayout.LayoutParams(MobileUi.dp(context, 40), MobileUi.dp(context, 40)));

        ImageView icon = new ImageView(context);
        icon.setImageResource(iconRes);
        icon.setColorFilter(color(context, R.color.mobile_primary));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(icon, new LinearLayout.LayoutParams(MobileUi.dp(context, 22), MobileUi.dp(context, 22)));
        return box;
    }

    private static void addArrow(Context context, LinearLayout row, int color, int sizeDp) {
        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ic_mobile_chevron_right);
        arrow.setColorFilter(color);
        arrow.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                MobileUi.dp(context, sizeDp), MobileUi.dp(context, sizeDp));
        ap.leftMargin = MobileUi.dp(context, 6);
        row.addView(arrow, ap);
    }

    private static boolean isLongValue(String value) {
        if (TextUtils.isEmpty(value)) return false;
        String v = value.trim();
        return v.length() > 16 || v.contains("://") || v.startsWith("/") || v.startsWith("file");
    }

    /** 地址/接口/DNS 等字段即使初始为空也使用上下两行布局，便于后续 setValue 展示长地址。 */
    private static boolean isLongFieldTitle(String title) {
        if (TextUtils.isEmpty(title)) return false;
        return title.contains("地址") || title.contains("接口") || title.contains("DNS");
    }

    private static void attachCopyOnLongClick(final View row, final TextView valueView) {
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                CharSequence text = valueView == null ? null : valueView.getText();
                if (TextUtils.isEmpty(text)) return false;
                MobileUi.copyToClipboard(v.getContext(), text.toString());
                MobileUi.toast(v.getContext(), "已复制");
                return true;
            }
        });
    }

    private static void applySelectableBackground(Context context, View view) {
        if (view == null) return;
        try {
            TypedValue out = new TypedValue();
            boolean resolved = context.getTheme().resolveAttribute(
                    android.R.attr.selectableItemBackgroundBorderless, out, true) && out.resourceId != 0;
            if (resolved) {
                view.setBackgroundResource(out.resourceId);
                return;
            }
        } catch (Throwable ignored) {
        }
        view.setBackgroundColor(Color.TRANSPARENT);
    }

    private static int color(Context context, int resId) {
        return context.getResources().getColor(resId);
    }
}
