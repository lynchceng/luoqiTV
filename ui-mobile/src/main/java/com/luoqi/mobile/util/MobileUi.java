package com.luoqi.mobile.util;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.github.tvbox.osc.util.DefaultConfig;
import com.luoqi.mobile.R;

import java.util.List;

/**
 * 手机端通用小工具：尺寸换算、提示、时间/文本处理、统一深色弹窗与重启。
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

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private MobileUi() {
    }

    public static void post(Runnable runnable) {
        if (runnable != null) MAIN.post(runnable);
    }

    public static int dp(Context context, float value) {
        if (context == null) return (int) value;
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public static void toast(Context context, String msg) {
        if (context == null || TextUtils.isEmpty(msg)) return;
        try {
            Toast.makeText(context.getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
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

    /** 文本输入弹窗。 */
    public static void input(Context context, String title, String hint, String value, boolean numeric, final OnText callback) {
        if (context == null || callback == null) return;
        final EditText edit = new EditText(context);
        edit.setSingleLine(true);
        edit.setHint(hint == null ? "" : hint);
        if (value != null) edit.setText(value);
        edit.setSelection(edit.getText() == null ? 0 : edit.getText().length());
        edit.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        edit.setTextColor(context.getResources().getColor(R.color.mobile_text_primary));
        edit.setHintTextColor(context.getResources().getColor(R.color.mobile_text_hint));
        int pad = dp(context, 16);
        FrameLayout box = new FrameLayout(context);
        box.setPadding(pad, dp(context, 8), pad, 0);
        box.addView(edit, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(context)
                .setTitle(title == null ? "" : title)
                .setView(box)
                .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        callback.onText(edit.getText().toString().trim());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 单选弹窗。 */
    public static void singleChoice(Context context, String title, List<String> items, int checked, final OnChoice callback) {
        if (context == null || callback == null) return;
        if (items == null || items.isEmpty()) {
            toast(context, "暂无可选项");
            return;
        }
        final String[] arr = items.toArray(new String[0]);
        if (checked < 0 || checked >= arr.length) checked = 0;
        new AlertDialog.Builder(context)
                .setTitle(title == null ? "" : title)
                .setSingleChoiceItems(arr, checked, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        dialog.dismiss();
                        callback.onChoice(which);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 多选弹窗。 */
    public static void multiChoice(Context context, String title, List<String> items, boolean[] checked, final OnMultiChoice callback) {
        if (context == null || callback == null) return;
        if (items == null || items.isEmpty()) {
            toast(context, "暂无可选项");
            return;
        }
        final String[] arr = items.toArray(new String[0]);
        final boolean[] state = new boolean[arr.length];
        if (checked != null) {
            System.arraycopy(checked, 0, state, 0, Math.min(checked.length, state.length));
        }
        new AlertDialog.Builder(context)
                .setTitle(title == null ? "" : title)
                .setMultiChoiceItems(arr, state, new android.content.DialogInterface.OnMultiChoiceClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which, boolean isChecked) {
                        state[which] = isChecked;
                    }
                })
                .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        callback.onChoice(state);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 确认弹窗。 */
    public static void confirm(Context context, String title, String msg, String positive, final Runnable onConfirm) {
        if (context == null || onConfirm == null) return;
        new AlertDialog.Builder(context)
                .setTitle(title == null ? "" : title)
                .setMessage(msg == null ? "" : msg)
                .setPositiveButton(TextUtils.isEmpty(positive) ? "确定" : positive, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        onConfirm.run();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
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
