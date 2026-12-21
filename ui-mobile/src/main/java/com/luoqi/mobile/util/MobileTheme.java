package com.luoqi.mobile.util;

import android.content.Context;

import androidx.appcompat.app.AppCompatDelegate;

import com.orhanobut.hawk.Hawk;

/**
 * 手机端全局配色风格管理（深色 / 浅色）。
 * - 配置使用手机端专属 key，独立 APK，不影响 TV 端。
 * - 基于 AppCompat DayNight：values/colors.xml（浅色，默认）+ values-night/colors.xml（深色）。
 * - 默认浅色。
 */
public final class MobileTheme {
    /** 手机端专属配色配置键，避免与 TV 端共用。 */
    public static final String KEY_THEME_STYLE = "mobile_theme_style";

    /** 浅色（白色系）。 */
    public static final int LIGHT = 0;
    /** 深色（黑色系）。 */
    public static final int DARK = 1;

    private MobileTheme() {
    }

    /** 读取当前配色风格：默认浅色。 */
    public static int get() {
        try {
            if (!Hawk.isBuilt()) return LIGHT;
            return Hawk.get(KEY_THEME_STYLE, LIGHT);
        } catch (Throwable t) {
            return LIGHT;
        }
    }

    public static boolean isLight() {
        return get() == LIGHT;
    }

    public static void set(int style) {
        try {
            Hawk.put(KEY_THEME_STYLE, style == DARK ? DARK : LIGHT);
        } catch (Throwable ignored) {
        }
    }

    /** 把当前配置映射到 AppCompat 的夜间模式，须在 Activity 创建前调用。 */
    public static void apply() {
        try {
            AppCompatDelegate.setDefaultNightMode(isLight()
                    ? AppCompatDelegate.MODE_NIGHT_NO
                    : AppCompatDelegate.MODE_NIGHT_YES);
        } catch (Throwable ignored) {
        }
    }

    /** 切换配色并立即生效（调用方负责重建当前界面）。 */
    public static void switchStyle(int style) {
        set(style);
        apply();
    }

    public static String name() {
        return isLight() ? "浅色" : "深色";
    }
}
