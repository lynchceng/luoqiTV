package com.luoqi.mobile.util;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.util.FileUtils;
import com.github.tvbox.osc.util.LOG;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.orhanobut.hawk.Hawk;

import java.io.File;

/**
 * 手机端恢复出厂设置：清空 Hawk 配置、Room 三张表、壁纸文件、文件缓存与 SharedPreferences。
 */
public final class MobileResetHelper {
    private MobileResetHelper() {
    }

    public static void resetToFactory(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();

        try {
            Hawk.deleteAll();
        } catch (Throwable t) {
            LOG.i("mobile-reset-hawk-error:" + t.getMessage());
        }

        try {
            RoomDataManger.deleteVodRecordAll();
            RoomDataManger.deleteVodCollectAll();
            RoomDataManger.deleteCacheAll();
        } catch (Throwable t) {
            LOG.i("mobile-reset-room-error:" + t.getMessage());
        }

        try {
            File wp = new File(app.getFilesDir(), "wp");
            if (wp.exists()) wp.delete();
        } catch (Throwable t) {
            LOG.i("mobile-reset-wallpaper-error:" + t.getMessage());
        }

        try {
            FileUtils.cleanDirectory(app.getFilesDir());
        } catch (Throwable t) {
            LOG.i("mobile-reset-files-error:" + t.getMessage());
        }
        try {
            FileUtils.cleanDirectory(app.getCacheDir());
        } catch (Throwable t) {
            LOG.i("mobile-reset-cache-error:" + t.getMessage());
        }
        try {
            File external = app.getExternalCacheDir();
            if (external != null) FileUtils.cleanDirectory(external);
        } catch (Throwable t) {
            LOG.i("mobile-reset-external-cache-error:" + t.getMessage());
        }

        try {
            ApplicationInfo info = app.getApplicationInfo();
            if (info != null && info.dataDir != null) {
                FileUtils.recursiveDelete(new File(info.dataDir, "shared_prefs"));
            }
        } catch (Throwable t) {
            LOG.i("mobile-reset-sp-error:" + t.getMessage());
        }

        try {
            SourceViewModel.clearRuntimeCache();
        } catch (Throwable t) {
            LOG.i("mobile-reset-runtime-error:" + t.getMessage());
        }
    }
}
