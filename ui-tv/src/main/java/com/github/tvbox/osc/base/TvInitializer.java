package com.github.tvbox.osc.base;

import com.github.tvbox.osc.callback.EmptyCallback;
import com.github.tvbox.osc.callback.LoadingCallback;
import com.kingja.loadsir.core.LoadSir;

import me.jessyan.autosize.AutoSizeConfig;
import me.jessyan.autosize.unit.Subunits;

/**
 * TV 端 UI 初始化：LoadSir 占位图 + AutoSize 1280 设计基准。
 * 原先放在 App.onCreate 中，迁移后仅 TV 端入口触发，避免影响手机端 Fragment 的尺寸计算。
 */
public final class TvInitializer {
    private static boolean initialized = false;

    private TvInitializer() {
    }

    public static synchronized void ensureInit() {
        if (initialized) return;
        initialized = true;
        try {
            LoadSir.beginBuilder()
                    .addCallback(new EmptyCallback())
                    .addCallback(new LoadingCallback())
                    .commit();
        } catch (Throwable th) {
            th.printStackTrace();
        }
        AutoSizeConfig.getInstance().setCustomFragment(true).getUnitsManager()
                .setSupportDP(false)
                .setSupportSP(false)
                .setSupportSubunits(Subunits.MM);
    }
}
