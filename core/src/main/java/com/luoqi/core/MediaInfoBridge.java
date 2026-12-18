package com.luoqi.core;

import com.google.gson.JsonObject;

/**
 * 播放信息桥：TV 端 DetailActivity/PlayFragment 与手机端播放页在活跃时注册当前播放信息，
 * 供 RemoteServer 的 /media 远程接口读取，避免 core 直接依赖具体 UI 类。
 */
public final class MediaInfoBridge {
    public interface Provider {
        JsonObject getMediaInfo();
    }

    private static volatile Provider provider;

    private MediaInfoBridge() {
    }

    public static void setProvider(Provider p) {
        provider = p;
    }

    public static void clearProvider(Provider p) {
        if (provider == p) provider = null;
    }

    public static JsonObject getMediaInfo() {
        Provider p = provider;
        if (p == null) return null;
        try {
            return p.getMediaInfo();
        } catch (Throwable th) {
            return null;
        }
    }
}
