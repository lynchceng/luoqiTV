package com.luoqi.mobile.util;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.github.tvbox.osc.util.DefaultConfig;
import com.luoqi.mobile.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端通用小工具：尺寸换算、提示、时间/文本处理、统一主题弹窗与重启。
 * 弹窗为自定义两列网格风格，宽度受控、跟随深浅主题，避免系统原生列表单行截断。
 */
public final class MobileUi {
    public interface OnText {
        void onText(String text);
    }

    public interface OnChoice {
        void onChoice(int which);
    }

    public interface OnMultiChoice {
        void onChoice(boolean[] checked);
    }

    /** 单行可删除选择弹窗回调：onSelect 选择某行；onDelete 删除某行，返回 true 关闭弹窗、false 保留并刷新列表。 */
    public interface OnSelectDelete {
        void onSelect(int which);

        boolean onDelete(int which);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static java.lang.ref.WeakReference<View> sToastViewRef;
    private static Runnable sToastRemoveRunnable;

    private MobileUi() {
    }

    public static void post(Runnable runnable) {
        if (runnable != null) MAIN.post(runnable);
    }

    public static int dp(Context context, float value) {
        if (context == null) return (int) value;
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /**
     * 手机端统一轻提示：使用 Activity 内部叠加层 + 固定 dp 字号渲染，
     * 不走系统 Toast（系统 Toast 使用应用上下文/系统字体缩放，设置大字体时提示文字会被放得很大）。
     * 找不到 Activity 时退回系统 Toast。
     */
    public static void toast(final Context context, final String msg) {
        if (context == null || TextUtils.isEmpty(msg)) return;
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        toast(context, msg);
                    }
                });
                return;
            }
            Activity activity = findActivity(context);
            if (activity == null || activity.isFinishing()) {
                Toast.makeText(context.getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
                return;
            }
            View rootView = activity.findViewById(android.R.id.content);
            if (!(rootView instanceof ViewGroup)) {
                Toast.makeText(context.getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
                return;
            }
            ViewGroup root = (ViewGroup) rootView;
            View old = sToastViewRef == null ? null : sToastViewRef.get();
            if (old != null && old.getParent() instanceof ViewGroup) {
                ((ViewGroup) old.getParent()).removeView(old);
            }
            if (sToastRemoveRunnable != null) MAIN.removeCallbacks(sToastRemoveRunnable);

            final TextView tv = new TextView(activity);
            tv.setText(msg);
            tv.setTextColor(0xFFFFFFFF);
            // 固定 dp 字号，避免随系统字体大小被放大
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
            tv.setGravity(Gravity.CENTER);
            tv.setMaxLines(4);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            int padH = dp(activity, 16);
            int padV = dp(activity, 10);
            tv.setPadding(padH, padV, padH, padV);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE61E222B);
            bg.setCornerRadius(dp(activity, 10));
            tv.setBackground(bg);
            int screenW = activity.getResources().getDisplayMetrics().widthPixels;
            tv.setMaxWidth((int) (screenW * 0.78f));
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.bottomMargin = dp(activity, 100);
            tv.setLayoutParams(lp);
            tv.setAlpha(0f);
            root.addView(tv);
            sToastViewRef = new java.lang.ref.WeakReference<>(tv);
            tv.animate().alpha(1f).setDuration(150).start();
            sToastRemoveRunnable = new Runnable() {
                @Override
                public void run() {
                    final View v = sToastViewRef == null ? null : sToastViewRef.get();
                    if (v != null) {
                        v.animate().alpha(0f).setDuration(180).withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                if (v.getParent() instanceof ViewGroup) {
                                    ((ViewGroup) v.getParent()).removeView(v);
                                }
                            }
                        }).start();
                    }
                }
            };
            MAIN.postDelayed(sToastRemoveRunnable, 1800L);
        } catch (Throwable t) {
            try {
                Toast.makeText(context.getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
        }
    }

    private static Activity findActivity(Context context) {
        Context c = context;
        int guard = 0;
        while (c instanceof android.content.ContextWrapper && guard++ < 10) {
            if (c instanceof Activity) return (Activity) c;
            c = ((android.content.ContextWrapper) c).getBaseContext();
        }
        return c instanceof Activity ? (Activity) c : null;
    }

    public static String formatTime(long ms) {
        if (ms < 0) ms = 0;
        long totalSeconds = ms / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0) {
            return String.format("%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format("%02d:%02d", minutes, seconds);
    }

    public static String stripHtml(String text) {
        if (TextUtils.isEmpty(text)) return "";
        String value = text.replaceAll("<[^>]+>", "");
        value = value.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">");
        return value.trim();
    }

    public static String safeUrl(String url) {
        if (TextUtils.isEmpty(url)) return "";
        try {
            String replaced = DefaultConfig.checkReplaceProxy(url);
            return replaced == null ? url : replaced;
        } catch (Throwable ignored) {
            return url;
        }
    }

    public static void copyToClipboard(Context context, String text) {
        if (context == null || text == null) return;
        try {
            ClipboardManager manager = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (manager != null) {
                manager.setPrimaryClip(ClipData.newPlainText(null, text));
            }
        } catch (Throwable ignored) {
        }
    }

    /* ==================== 弹窗骨架 ==================== */

    private static class DialogHolder {
        AlertDialog dialog;

        void dismiss() {
            try {
                if (dialog != null) dialog.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    private static LinearLayout dialogRoot(Context context, String title) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 4));
        // 弹窗内容自带圆角主题背景，避免系统默认深色窗口背景在浅色模式下出现黑屏/黑底。
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(context.getResources().getColor(R.color.mobile_panel_bg));
        bg.setCornerRadius(dp(context, 14));
        root.setBackgroundDrawable(bg);

        if (!TextUtils.isEmpty(title)) {
            TextView tv = new TextView(context);
            tv.setText(title);
            tv.setTextColor(context.getResources().getColor(R.color.mobile_text_primary));
            tv.setTextSize(15);
            tv.setTypeface(null, android.graphics.Typeface.BOLD);
            tv.setPadding(0, 0, 0, dp(context, 8));
            root.addView(tv);
        }
        return root;
    }

    private static View buttonBar(Context context, final DialogHolder holder,
                                  String positive, final Runnable onPositive) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(context, 6), 0, 0);

        TextView cancel = dialogButton(context, "取消");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                holder.dismiss();
            }
        });
        bar.addView(cancel);

        if (!TextUtils.isEmpty(positive)) {
            TextView ok = dialogButton(context, positive);
            ok.setTypeface(null, android.graphics.Typeface.BOLD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(context, 14);
            ok.setLayoutParams(lp);
            ok.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    holder.dismiss();
                    if (onPositive != null) onPositive.run();
                }
            });
            bar.addView(ok);
        }
        return bar;
    }

    private static TextView dialogButton(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(context.getResources().getColor(R.color.mobile_primary));
        tv.setTextSize(14);
        tv.setPadding(dp(context, 10), dp(context, 6), dp(context, 10), dp(context, 6));
        // setBackgroundResource 只接受 drawable 资源 id，直接传 android.R.attr.* 会在
        // 弹窗 inflate 时抛 Resources$NotFoundException 导致点击设置项闪退。
        // 先通过当前主题把 attr 解析成真实资源 id，解析不到则退化为纯色按压背景。
        TypedValue out = new TypedValue();
        boolean resolved = false;
        try {
            resolved = context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true)
                    && out.resourceId != 0;
        } catch (Throwable ignored) {
        }
        if (resolved) {
            try {
                tv.setBackgroundResource(out.resourceId);
            } catch (Throwable ignored) {
                tv.setBackgroundColor(Color.TRANSPARENT);
            }
        } else {
            tv.setBackgroundColor(Color.TRANSPARENT);
        }
        return tv;
    }

    /** 显示弹窗并约束宽度为「屏宽 - 32dp」，防止内容/按钮被裁切。 */
    private static AlertDialog showDialog(Context context, View content) {
        try {
            // 使用独立的 DayNight 弹窗主题，避免 Activity 主题变化导致弹窗窗口背景变黑。
            Context dialogContext = new ContextThemeWrapper(context, R.style.MobileTheme_Dialog);
            AlertDialog dialog = new AlertDialog.Builder(dialogContext)
                    .setView(content, 0, 0, 0, 0)
                    .create();
            dialog.setCanceledOnTouchOutside(true);
            dialog.show();
            try {
                Window window = dialog.getWindow();
                if (window != null) {
                    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    int margin = dp(context, 10);
                    int width = context.getResources().getDisplayMetrics().widthPixels - margin * 2;
                    window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
                }
            } catch (Throwable ignored) {
            }
            return dialog;
        } catch (Throwable t) {
            // 极端场景（Activity 已结束/窗口令牌失效等）下不允许把整个 App 带崩。
            toast(context, "无法弹出设置窗口，请重试");
            return null;
        }
    }

    /* ==================== 选择项视图 ==================== */

    private static String[] splitText(String text) {
        if (text == null) return new String[]{"", ""};
        String s = text.trim();
        int sep = s.indexOf(" | ");
        if (sep > 0) return new String[]{s.substring(0, sep).trim(), s.substring(sep + 3).trim()};
        int http = s.indexOf("http://");
        if (http < 0) http = s.indexOf("https://");
        if (http > 0) return new String[]{s.substring(0, http).trim(), s.substring(http).trim()};
        return new String[]{s, ""};
    }

    private static GradientDrawable itemBackground(Context context, boolean selected) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(context, 8));
        if (selected) {
            d.setColor(context.getResources().getColor(R.color.mobile_primary_soft));
            d.setStroke(dp(context, 1), context.getResources().getColor(R.color.mobile_primary));
        } else {
            d.setColor(context.getResources().getColor(R.color.mobile_surface));
            d.setStroke(dp(context, 1), context.getResources().getColor(R.color.mobile_card_border));
        }
        return d;
    }

    /** 紧凑型单选/多选指示器背景（16dp，避免原生 RadioButton 体积过大挤占文字空间）。 */
    private static GradientDrawable indicatorBackground(Context context, boolean active, boolean circle) {
        GradientDrawable d = new GradientDrawable();
        if (circle) {
            d.setShape(GradientDrawable.OVAL);
        } else {
            d.setCornerRadius(dp(context, 4));
        }
        int primary = context.getResources().getColor(R.color.mobile_primary);
        if (active) {
            d.setColor(primary);
            d.setStroke(dp(context, 1), primary);
        } else {
            d.setColor(Color.TRANSPARENT);
            d.setStroke(dp(context, 1), context.getResources().getColor(R.color.mobile_text_hint));
        }
        return d;
    }

    private static class ChoiceAdapter extends BaseAdapter {
        private final Context context;
        private final List<String> data;
        private final boolean multi;
        private final boolean[] checked;
        private final DialogHolder holder;
        private final OnChoice singleCallback;
        private final OnMultiChoice multiCallback;
        private int selected;
        private final int itemHeightPx;
        private final int itemHeightDp;

        ChoiceAdapter(Context context, List<String> data, boolean multi, int selected,
                      boolean[] checked, DialogHolder holder,
                      OnChoice singleCallback, OnMultiChoice multiCallback) {
            this.context = context;
            this.data = data;
            this.multi = multi;
            this.selected = selected;
            this.checked = checked;
            this.holder = holder;
            this.singleCallback = singleCallback;
            this.multiCallback = multiCallback;
            this.itemHeightDp = 40;
            this.itemHeightPx = dp(context, itemHeightDp);
        }

        void setAllChecked(boolean value) {
            if (!multi || checked == null) return;
            for (int i = 0; i < checked.length; i++) checked[i] = value;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public Object getItem(int position) {
            return data.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            try {
                return buildChoiceRow(position);
            } catch (Throwable t) {
                TextView fallback = new TextView(context);
                fallback.setText("选项加载失败");
                fallback.setTextColor(context.getResources().getColor(R.color.mobile_text_secondary));
                fallback.setTextSize(14);
                fallback.setPadding(dp(context, 12), dp(context, 14), dp(context, 12), dp(context, 14));
                return fallback;
            }
        }

        private View buildChoiceRow(final int position) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(itemHeightPx);
            row.setPadding(dp(context, 8), dp(context, 3), dp(context, 4), dp(context, 3));
            row.setLayoutParams(new AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, itemHeightPx));

            boolean active = multi ? checked[position] : selected == position;
            row.setBackgroundDrawable(itemBackground(context, active));

            // 使用自绘的 18dp 紧凑指示器替代原生 RadioButton/CheckBox，
            // 避免原生控件图标过大、挤占文字显示空间。
            TextView indicator = new TextView(context);
            indicator.setGravity(Gravity.CENTER);
            indicator.setTextSize(9);
            indicator.setTypeface(null, android.graphics.Typeface.BOLD);
            indicator.setTextColor(Color.WHITE);
            indicator.setBackgroundDrawable(indicatorBackground(context, active, !multi));
            indicator.setText(multi ? (active ? "✓" : "") : (active ? "●" : ""));
            indicator.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(context, 16), dp(context, 16)));
            row.addView(indicator);

            String[] parts = splitText(data.get(position));
            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            tp.leftMargin = dp(context, 6);
            texts.setLayoutParams(tp);

            TextView main = new TextView(context);
            main.setText(parts[0]);
            main.setTextColor(context.getResources().getColor(R.color.mobile_text_primary));
            main.setTextSize(13);
            main.setMaxLines(1);
            main.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(main);

            if (!TextUtils.isEmpty(parts[1])) {
                TextView sub = new TextView(context);
                sub.setText(parts[1]);
                sub.setTextColor(context.getResources().getColor(R.color.mobile_text_secondary));
                sub.setTextSize(10);
                sub.setMaxLines(1);
                sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                texts.addView(sub);
            }
            row.addView(texts);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (multi) {
                        checked[position] = !checked[position];
                        notifyDataSetChanged();
                    } else {
                        selected = position;
                        notifyDataSetChanged();
                        holder.dismiss();
                        if (singleCallback != null) singleCallback.onChoice(position);
                    }
                }
            });
            return row;
        }
    }

    private static GridView buildGrid(Context context, ChoiceAdapter adapter, int count, int columns) {
        GridView grid = new GridView(context);
        grid.setNumColumns(columns);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(context, 6));
        grid.setVerticalSpacing(dp(context, 4));
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setCacheColorHint(Color.TRANSPARENT);
        grid.setAdapter(adapter);

        int rows = (count + columns - 1) / columns;
        int wanted = dp(context, rows * adapter.itemHeightDp + Math.max(0, rows - 1) * 4 + 4);
        int max = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.58f);
        grid.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.min(wanted, max)));
        return grid;
    }

    /* ==================== 对外弹窗方法 ==================== */

    /** 文本输入弹窗。 */
    public static void input(Context context, String title, String hint, String value,
                             boolean numeric, final OnText callback) {
        if (context == null || callback == null) return;
        final EditText edit = new EditText(context);
        edit.setSingleLine(true);
        edit.setHint(hint == null ? "" : hint);
        if (value != null) edit.setText(value);
        edit.setSelection(edit.getText() == null ? 0 : edit.getText().length());
        edit.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        edit.setTextColor(context.getResources().getColor(R.color.mobile_text_primary));
        edit.setHintTextColor(context.getResources().getColor(R.color.mobile_text_hint));
        edit.setTextSize(15);
        edit.setPadding(dp(context, 10), dp(context, 10), dp(context, 10), dp(context, 10));

        final DialogHolder holder = new DialogHolder();
        LinearLayout root = dialogRoot(context, title);
        root.addView(edit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(buttonBar(context, holder, "确定", new Runnable() {
            @Override
            public void run() {
                callback.onText(edit.getText() == null ? "" : edit.getText().toString().trim());
            }
        }));
        holder.dialog = showDialog(context, root);
        if (holder.dialog != null) {
            // 输入弹窗关闭时主动收起键盘，避免键盘残留把设置页压缩/遮挡。
            holder.dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override
                public void onDismiss(DialogInterface d) {
                    try {
                        InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
                        if (imm != null) {
                            imm.hideSoftInputFromWindow(edit.getWindowToken(), 0);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
    }

    /** 单选弹窗（默认单列，点击即选中）。 */
    public static void singleChoice(Context context, String title, List<String> items,
                                    int checked, final OnChoice callback) {
        singleChoice(context, title, items, checked, 1, callback);
    }

    /** 单选弹窗（columns=1 单列 / 2 两列 / 4 四列网格，点击即选中）。 */
    public static void singleChoice(Context context, String title, List<String> items,
                                    int checked, int columns, final OnChoice callback) {
        if (context == null || callback == null) return;
        if (items == null || items.isEmpty()) {
            toast(context, "暂无可选项");
            return;
        }
        final List<String> data = new ArrayList<>(items);
        if (checked < 0 || checked >= data.size()) checked = 0;
        int col = Math.max(1, Math.min(columns, 4));

        DialogHolder holder = new DialogHolder();
        LinearLayout root = dialogRoot(context, title);
        ChoiceAdapter adapter = new ChoiceAdapter(context, data, false, checked, null,
                holder, callback, null);
        root.addView(buildGrid(context, adapter, data.size(), col));
        root.addView(buttonBar(context, holder, null, null));
        holder.dialog = showDialog(context, root);
    }

    /**
     * 单行可删除选择弹窗（接口历史 / 线路用）：一行一个，默认高亮当前项；
     * 点击整行即选中（onSelect），点击右侧删除图标即删除（onDelete）。
     * onDelete 返回 true 表示删除后关闭弹窗（例如删除当前线路需回到主页），
     * 返回 false 表示移除该行并原地刷新列表。
     */
    public static void singleChoiceWithDelete(Context context, String title,
                                              final List<String> items, int checked,
                                              final OnSelectDelete callback) {
        if (context == null || callback == null) return;
        if (items == null || items.isEmpty()) {
            toast(context, "暂无可选项");
            return;
        }
        final List<String> data = new ArrayList<>(items);
        final int[] selected = {checked};
        if (selected[0] < 0 || selected[0] >= data.size()) selected[0] = 0;

        final DialogHolder holder = new DialogHolder();
        LinearLayout root = dialogRoot(context, title);

        final ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final int rowHeight = dp(context, 48);
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = new Runnable() {
            @Override
            public void run() {
                list.removeAllViews();
                for (int i = 0; i < data.size(); i++) {
                    final int position = i;
                    LinearLayout row = new LinearLayout(context);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setMinimumHeight(rowHeight);
                    row.setPadding(dp(context, 8), dp(context, 3), dp(context, 4), dp(context, 3));
                    row.setLayoutParams(new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, rowHeight));

                    boolean active = selected[0] == position;
                    row.setBackgroundDrawable(itemBackground(context, active));

                    TextView indicator = new TextView(context);
                    indicator.setGravity(Gravity.CENTER);
                    indicator.setTextSize(9);
                    indicator.setTypeface(null, android.graphics.Typeface.BOLD);
                    indicator.setTextColor(Color.WHITE);
                    indicator.setBackgroundDrawable(indicatorBackground(context, active, true));
                    indicator.setText(active ? "●" : "");
                    indicator.setLayoutParams(new LinearLayout.LayoutParams(
                            dp(context, 16), dp(context, 16)));
                    row.addView(indicator);

                    String[] parts = splitText(data.get(position));
                    LinearLayout texts = new LinearLayout(context);
                    texts.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                    tp.leftMargin = dp(context, 6);
                    texts.setLayoutParams(tp);

                    TextView main = new TextView(context);
                    main.setText(parts[0]);
                    main.setTextColor(context.getResources().getColor(R.color.mobile_text_primary));
                    main.setTextSize(13);
                    main.setMaxLines(1);
                    main.setEllipsize(TextUtils.TruncateAt.END);
                    texts.addView(main);

                    if (!TextUtils.isEmpty(parts[1])) {
                        TextView sub = new TextView(context);
                        sub.setText(parts[1]);
                        sub.setTextColor(context.getResources().getColor(R.color.mobile_text_secondary));
                        sub.setTextSize(10);
                        sub.setMaxLines(1);
                        sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                        texts.addView(sub);
                    }
                    row.addView(texts);

                    ImageView del = new ImageView(context);
                    del.setImageResource(R.drawable.ic_mobile_delete);
                    del.setColorFilter(context.getResources().getColor(R.color.mobile_text_hint));
                    int delSize = dp(context, 34);
                    del.setLayoutParams(new LinearLayout.LayoutParams(delSize, delSize));
                    del.setPadding(dp(context, 8), dp(context, 8), dp(context, 4), dp(context, 8));
                    del.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    del.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            boolean close = callback.onDelete(position);
                            if (close) {
                                holder.dismiss();
                            } else {
                                if (position < selected[0]) selected[0]--;
                                else if (position == selected[0]) selected[0] = 0;
                                data.remove(position);
                                refresh[0].run();
                            }
                        }
                    });
                    row.addView(del);

                    row.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            holder.dismiss();
                            callback.onSelect(position);
                        }
                    });
                    list.addView(row);
                }
                int wanted = data.size() * rowHeight + dp(context, 4);
                int max = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.6f);
                scroll.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.min(wanted, max)));
            }
        };
        refresh[0].run();
        root.addView(scroll);
        root.addView(buttonBar(context, holder, null, null));
        holder.dialog = showDialog(context, root);
    }

    /** 多选弹窗（默认单列，确定后回传）。 */
    public static void multiChoice(Context context, String title, List<String> items,
                                   boolean[] checked, final OnMultiChoice callback) {
        multiChoice(context, title, items, checked, 1, callback);
    }

    /** 多选弹窗（columns=1 单列 / 2 两列网格，确定后回传）。 */
    public static void multiChoice(Context context, String title, List<String> items,
                                   boolean[] checked, int columns, final OnMultiChoice callback) {
        if (context == null || callback == null) return;
        if (items == null || items.isEmpty()) {
            toast(context, "暂无可选项");
            return;
        }
        final List<String> data = new ArrayList<>(items);
        final boolean[] state = new boolean[data.size()];
        if (checked != null) {
            System.arraycopy(checked, 0, state, 0, Math.min(checked.length, state.length));
        }
        int col = columns >= 2 ? 2 : 1;

        DialogHolder holder = new DialogHolder();
        LinearLayout root = dialogRoot(context, title);
        ChoiceAdapter adapter = new ChoiceAdapter(context, data, true, -1, state,
                holder, null, callback);
        root.addView(buildGrid(context, adapter, data.size(), col));
        root.addView(multiChoiceButtonBar(context, holder, adapter, new Runnable() {
            @Override
            public void run() {
                if (callback != null) callback.onChoice(state);
            }
        }));
        holder.dialog = showDialog(context, root);
    }

    /** 多选弹窗底部栏：左侧「全选 / 全不选」，右侧「取消 / 确定」。 */
    private static View multiChoiceButtonBar(Context context, final DialogHolder holder,
                                             final ChoiceAdapter adapter,
                                             final Runnable onPositive) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(context, 6), 0, 0);

        TextView selectAll = dialogButton(context, "全选");
        selectAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                adapter.setAllChecked(true);
            }
        });
        bar.addView(selectAll);

        TextView selectNone = dialogButton(context, "全不选");
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np.leftMargin = dp(context, 2);
        selectNone.setLayoutParams(np);
        selectNone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                adapter.setAllChecked(false);
            }
        });
        bar.addView(selectNone);

        View spacer = new View(context);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1));
        bar.addView(spacer);

        TextView cancel = dialogButton(context, "取消");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                holder.dismiss();
            }
        });
        bar.addView(cancel);

        TextView ok = dialogButton(context, "确定");
        ok.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        op.leftMargin = dp(context, 10);
        ok.setLayoutParams(op);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                holder.dismiss();
                if (onPositive != null) onPositive.run();
            }
        });
        bar.addView(ok);
        return bar;
    }

    /** 确认弹窗。 */
    public static void confirm(Context context, String title, String msg,
                               String positive, final Runnable onConfirm) {
        if (context == null || onConfirm == null) return;
        DialogHolder holder = new DialogHolder();
        LinearLayout root = dialogRoot(context, title);
        TextView message = new TextView(context);
        message.setText(msg == null ? "" : msg);
        message.setTextColor(context.getResources().getColor(R.color.mobile_text_secondary));
        message.setTextSize(14);
        message.setPadding(0, 0, 0, dp(context, 4));
        root.addView(message);
        root.addView(buttonBar(context, holder,
                TextUtils.isEmpty(positive) ? "确定" : positive, onConfirm));
        holder.dialog = showDialog(context, root);
    }

    /** 纯提示弹窗（仅关闭按钮）。 */
    public static void info(Context context, String title, String msg) {
        if (context == null) return;
        DialogHolder holder = new DialogHolder();
        LinearLayout root = dialogRoot(context, title);
        TextView message = new TextView(context);
        message.setText(msg == null ? "" : msg);
        message.setTextColor(context.getResources().getColor(R.color.mobile_text_secondary));
        message.setTextSize(14);
        message.setLineSpacing(dp(context, 2), 1f);
        message.setPadding(0, 0, 0, dp(context, 4));
        root.addView(message);
        root.addView(buttonBar(context, holder, "关闭", new Runnable() {
            @Override
            public void run() {
            }
        }));
        holder.dialog = showDialog(context, root);
    }

    /** 底部弹层（圆角顶部面板，贴合屏幕底部，用于快搜/播放设置/选集面板）。 */
    public static AlertDialog bottomSheet(Context context, View content) {
        if (context == null || content == null) return null;
        try {
            Context dialogContext = new ContextThemeWrapper(context, R.style.MobileTheme_Dialog);
            AlertDialog dialog = new AlertDialog.Builder(dialogContext)
                    .setView(content, 0, 0, 0, 0)
                    .create();
            dialog.setCanceledOnTouchOutside(true);
            dialog.show();
            try {
                Window window = dialog.getWindow();
                if (window != null) {
                    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    window.setGravity(Gravity.BOTTOM);
                    int width = context.getResources().getDisplayMetrics().widthPixels;
                    window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
                }
            } catch (Throwable ignored) {
            }
            return dialog;
        } catch (Throwable t) {
            toast(context, "无法弹出窗口，请重试");
            return null;
        }
    }

    /**
     * 右侧半透明面板（播放器内菜单用）：贴合屏幕右侧、高度铺满、宽度约占屏宽 40%，
     * 不遮挡左侧播放画面；点击面板外区域可关闭。
     */
    public static AlertDialog rightPanel(Context context, View content) {
        if (context == null || content == null) return null;
        try {
            Context dialogContext = new ContextThemeWrapper(context, R.style.MobileTheme_Dialog);
            AlertDialog dialog = new AlertDialog.Builder(dialogContext)
                    .setView(content, 0, 0, 0, 0)
                    .create();
            dialog.setCanceledOnTouchOutside(true);
            dialog.show();
            try {
                Window window = dialog.getWindow();
                if (window != null) {
                    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    window.setGravity(Gravity.END);
                    int screenW = context.getResources().getDisplayMetrics().widthPixels;
                    int width = Math.min(dp(context, 350), (int) (screenW * 0.42f));
                    window.setLayout(width, WindowManager.LayoutParams.MATCH_PARENT);
                }
            } catch (Throwable ignored) {
            }
            ViewGroup.LayoutParams lp = content.getLayoutParams();
            if (lp != null) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                content.setLayoutParams(lp);
            }
            try {
                content.setMinimumHeight(context.getResources().getDisplayMetrics().heightPixels);
            } catch (Throwable ignored) {
            }
            return dialog;
        } catch (Throwable t) {
            toast(context, "无法弹出窗口，请重试");
            return null;
        }
    }

    /**
     * 复位窗口缩放/位移变换：部分机型在反复全屏与横竖屏切换时，
     * 系统旋转过渡动画会把 DecorView 或内容根视图的 scaleX/scaleY 残留放大，
     * 导致画面比例、字体、图标一起被放大很多倍。显式复位为 1x 可消除该残留，
     * 并同步重新锁定播放页的标准字体缩放（避免配置变化后系统字体缩放被写回）。
     */
    public static void resetWindowTransform(Activity activity) {
        if (activity == null) return;
        try {
            if (activity instanceof com.luoqi.mobile.ui.BaseMobileActivity) {
                ((com.luoqi.mobile.ui.BaseMobileActivity) activity).enforceDefaultFontScale();
            }
        } catch (Throwable ignored) {
        }
        try {
            View decor = activity.getWindow().getDecorView();
            if (decor != null) {
                decor.setScaleX(1f);
                decor.setScaleY(1f);
                decor.setTranslationX(0f);
                decor.setTranslationY(0f);
                decor.setRotation(0f);
            }
            View content = activity.findViewById(android.R.id.content);
            if (content != null) {
                resetViewTransform(content);
                if (content instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) content;
                    for (int i = 0; i < group.getChildCount(); i++) {
                        resetViewTransform(group.getChildAt(i));
                    }
                }
                ViewGroup.LayoutParams lp = content.getLayoutParams();
                if (lp != null && (lp.width != ViewGroup.LayoutParams.MATCH_PARENT
                        || lp.height != ViewGroup.LayoutParams.MATCH_PARENT)) {
                    lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                    lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                    content.setLayoutParams(lp);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void resetViewTransform(View view) {
        if (view == null) return;
        view.setScaleX(1f);
        view.setScaleY(1f);
        view.setTranslationX(0f);
        view.setTranslationY(0f);
        view.setRotation(0f);
    }

    /**
     * 允许播放页窗口延伸到刘海 / 水滴 / 挖孔区域。
     * 否则横屏全屏时系统会把整个窗口限制在挖孔安全区之外，导致画面一侧出现无法消除的黑边。
     */
    public static void applyFullscreenCutout(Activity activity) {
        if (activity == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                } else {
                    lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                }
                activity.getWindow().setAttributes(lp);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 重启应用。 */
    public static void restartApp(Context context) {
        if (context == null) return;
        try {
            Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                context.startActivity(intent);
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(0);
            }
        } catch (Throwable ignored) {
        }
    }
}
