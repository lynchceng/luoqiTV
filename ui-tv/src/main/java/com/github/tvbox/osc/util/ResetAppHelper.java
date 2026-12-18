package com.github.tvbox.osc.util;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import com.github.tvbox.osc.base.BaseActivity;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.orhanobut.hawk.Hawk;

import java.io.File;

/**
 * 恢复出厂设置：清空全部本地持久化数据，使应用回到首次安装状态。
 */
public final class ResetAppHelper {

    private ResetAppHelper() {
    }

    /**
     * 清空顺序：配置键值 -> 数据库 -> 壁纸 -> 文件缓存 -> SharedPreferences -> 运行时缓存。
     * 所有步骤相互独立，单项失败不影响其余清理；随后由调用方杀进程重启。
     */
    public static void resetToFactory(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();

        // 1. Hawk：配置线路、自定义设置、历史线路、弹幕/直播、搜索历史等全部键值
        try {
            Hawk.deleteAll();
        } catch (Throwable t) {
            LOG.i("echo-reset-hawk-error:" + t.getMessage());
        }

        // 2. Room：播放历史、收藏、接口缓存，三张表全部清空
        try {
            RoomDataManger.deleteVodRecordAll();
            RoomDataManger.deleteVodCollectAll();
            RoomDataManger.deleteCacheAll();
        } catch (Throwable t) {
            LOG.i("echo-reset-room-error:" + t.getMessage());
        }

        // 3. 壁纸：删除下载/设置的壁纸文件，清掉内存 Drawable，并立即恢复默认壁纸
        try {
            File wp = new File(app.getFilesDir(), "wp");
            if (wp.exists()) wp.delete();
            BaseActivity.clearGlobalWallpaper();
            if (context instanceof BaseActivity) {
                ((BaseActivity) context).changeWallpaper(true);
            }
        } catch (Throwable t) {
            LOG.i("echo-reset-wallpaper-error:" + t.getMessage());
        }

        // 4. 文件缓存：配置缓存、csp 蜘蛛、播放器/下载/JS 缓存、自定义配置文件
        try {
            FileUtils.cleanDirectory(app.getFilesDir());
        } catch (Throwable t) {
            LOG.i("echo-reset-files-error:" + t.getMessage());
        }
        try {
            FileUtils.cleanDirectory(app.getCacheDir());
        } catch (Throwable t) {
            LOG.i("echo-reset-cache-error:" + t.getMessage());
        }
        try {
            File external = app.getExternalCacheDir();
            if (external != null) FileUtils.cleanDirectory(external);
        } catch (Throwable t) {
            LOG.i("echo-reset-external-cache-error:" + t.getMessage());
        }

        // 5. SharedPreferences：Hawk2、crypto.KEY_256、音轨、迅雷 ID、推荐历史等
        try {
            ApplicationInfo info = app.getApplicationInfo();
            if (info != null && info.dataDir != null) {
                FileUtils.recursiveDelete(new File(info.dataDir, "shared_prefs"));
            }
        } catch (Throwable t) {
            LOG.i("echo-reset-sp-error:" + t.getMessage());
        }

        // 6. 运行时静态缓存：分类/扩展缓存
        try {
            SourceViewModel.clearRuntimeCache();
        } catch (Throwable t) {
            LOG.i("echo-reset-runtime-error:" + t.getMessage());
        }
    }
}
