package com.luoqi.core;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.app.UiModeManager;

import com.github.tvbox.osc.util.HawkConfig;
import com.orhanobut.hawk.Hawk;

/**
 * 设备形态判定：决定 RouterActivity 进入 TV 端还是手机端。
 * 支持在手机端设置页里强制切换，便于在电视盒子上调试手机 UI，或在手机上调试 TV UI。
 */
public final class DeviceMode {
    public static final int MODE_AUTO = 0;
    public static final int MODE_TV = 1;
    public static final int MODE_MOBILE = 2;

    private static Boolean cachedTv;

    private DeviceMode() {
    }

    public static boolean isTv(Context context) {
        if (context == null) return false;
        Context app = context.getApplicationContext();
        int override = Hawk.get(HawkConfig.UI_MODE, MODE_AUTO);
        if (override == MODE_TV) return true;
        if (override == MODE_MOBILE) return false;
        if (cachedTv != null) return cachedTv;
        cachedTv = detectTv(app);
        return cachedTv;
    }

    private static boolean detectTv(Context context) {
        try {
            UiModeManager uiModeManager = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
            if (uiModeManager != null
                    && uiModeManager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            PackageManager pm = context.getPackageManager();
            if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                    || pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION)) {
                return true;
            }
            boolean hasTouch = pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
            boolean largeScreen = (context.getResources().getConfiguration().screenLayout
                    & Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE;
            return !hasTouch && largeScreen;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void clearCache() {
        cachedTv = null;
    }

    public static String getModeName(Context context) {
        int override = Hawk.get(HawkConfig.UI_MODE, MODE_AUTO);
        if (override == MODE_TV) return "强制 TV 模式";
        if (override == MODE_MOBILE) return "强制手机模式";
        return isTv(context) ? "自动：TV 模式" : "自动：手机模式";
    }
}
