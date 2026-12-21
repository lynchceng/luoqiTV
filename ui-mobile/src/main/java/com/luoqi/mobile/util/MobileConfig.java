package com.luoqi.mobile.util;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.util.HawkConfig;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端配置加载门面：复用 core 的 ApiConfig 加载点播配置与 spider jar，
 * 保证首页 / 直播 / 搜索等页面在进入时配置已经就绪，并避免重复拉取。
 */
public final class MobileConfig {
    public interface Callback {
        void onReady(boolean hasConfig);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Callback> WAITERS = new ArrayList<>();
    private static boolean configDone = false;
    private static boolean jarDone = false;
    private static boolean loading = false;

    private MobileConfig() {
    }

    public static boolean hasConfig() {
        return !TextUtils.isEmpty(Hawk.get(HawkConfig.API_URL, ""));
    }

    public static synchronized boolean isReady() {
        return configDone && jarDone;
    }

    public static synchronized boolean isLoading() {
        return loading;
    }

    public static synchronized void ensure(Activity activity, Callback callback) {
        if (callback == null) return;
        if (configDone && jarDone) {
            final boolean has = hasConfig();
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    callback.onReady(has);
                }
            });
            return;
        }
        WAITERS.add(callback);
        if (loading) return;
        loading = true;
        stepLoad(activity);
    }

    /** 配置地址变化后强制重新加载。 */
    public static synchronized void reload(Activity activity, Callback callback) {
        configDone = false;
        jarDone = false;
        loading = false;
        WAITERS.clear();
        ensure(activity, callback);
    }

    private static void stepLoad(Activity activity) {
        if (configDone) {
            String spider = ApiConfig.get().getSpider();
            if (TextUtils.isEmpty(spider)) {
                jarDone = true;
                finish();
                return;
            }
            ApiConfig.get().loadJar(false, spider, new ApiConfig.LoadConfigCallback() {
                @Override
                public void success() {
                    jarDone = true;
                    finish();
                }

                @Override
                public void notice(String msg) {
                }

                @Override
                public void error(String msg) {
                    jarDone = true;
                    finish();
                }
            });
            return;
        }
        ApiConfig.get().loadConfig(false, new ApiConfig.LoadConfigCallback() {
            @Override
            public void success() {
                configDone = true;
                String spider = ApiConfig.get().getSpider();
                if (TextUtils.isEmpty(spider)) {
                    jarDone = true;
                    finish();
                } else {
                    stepLoad(activity);
                }
            }

            @Override
            public void notice(String msg) {
            }

            @Override
            public void error(String msg) {
                configDone = true;
                jarDone = true;
                finish();
            }
        }, activity);
    }

    private static void finish() {
        final List<Callback> callbacks;
        synchronized (MobileConfig.class) {
            loading = false;
            callbacks = new ArrayList<>(WAITERS);
            WAITERS.clear();
        }
        final boolean has = hasConfig();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                for (Callback callback : callbacks) {
                    try {
                        callback.onReady(has);
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    public static synchronized void reset() {
        configDone = false;
        jarDone = false;
        loading = false;
        WAITERS.clear();
    }
}
