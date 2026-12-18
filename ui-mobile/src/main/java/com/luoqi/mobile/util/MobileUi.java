package com.luoqi.mobile.util;

import android.content.Context;
import android.text.TextUtils;
import android.widget.Toast;

import com.github.tvbox.osc.util.DefaultConfig;

/**
 * 手机端通用小工具。
 */
public final class MobileUi {
    private MobileUi() {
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
}
