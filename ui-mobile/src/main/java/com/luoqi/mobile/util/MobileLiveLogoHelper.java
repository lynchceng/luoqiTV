package com.luoqi.mobile.util;

import android.text.TextUtils;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.util.EpgUtil;
import com.github.tvbox.osc.util.HawkConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.orhanobut.hawk.Hawk;

/**
 * 手机端直播频道台标解析：对齐 TV 端 LivePlayActivity.updateCurrentChannelIcon()。
 * <p>
 * 优先级：
 * 1. 频道自身 channelLogo；
 * 2. 当前直播源配置（LIVE_GROUP_LIST 第 liveGroupIndex 项）的 logo 字段：
 *    - 为空：使用内置 EPG 数据中的台标；
 *    - 为 "false"：禁用台标；
 *    - 其他：作为模板，支持 {name} 占位（替换为 EPG 频道名或频道名）。
 */
public final class MobileLiveLogoHelper {
    private MobileLiveLogoHelper() {
    }

    /** 读取当前直播源配置的 logo 模板（空串表示未配置，false 表示禁用）。 */
    public static String readLogoPattern() {
        try {
            int position = ApiConfig.getLiveGroupIndex();
            Object value = Hawk.get(HawkConfig.LIVE_GROUP_LIST, new JsonArray());
            JsonArray groups = null;
            if (value instanceof JsonArray) {
                groups = (JsonArray) value;
            } else if (value instanceof String && !TextUtils.isEmpty((String) value)) {
                groups = com.google.gson.JsonParser.parseString((String) value).getAsJsonArray();
            }
            if (groups == null || groups.size() == 0 || position < 0 || position >= groups.size()) {
                return "";
            }
            JsonObject obj = groups.get(position).getAsJsonObject();
            if (obj != null && obj.has("logo") && !obj.get("logo").isJsonNull()) {
                return obj.get("logo").getAsString();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** 解析频道台标地址，返回空串表示无可用台标（调用方回退为序号/首字）。 */
    public static String resolveLogo(LiveChannelItem item, String logoPattern) {
        if (item == null) return "";
        String channelName = item.getChannelName() == null ? "" : item.getChannelName();
        String channelLogo = item.getChannelLogo();
        if (!TextUtils.isEmpty(channelLogo)) return channelLogo;

        String channelNameReal = baseChannelName(channelName);
        String epgTagName = channelNameReal;
        if (TextUtils.isEmpty(logoPattern)) {
            String[] epgInfo = epgInfo(channelNameReal);
            if (epgInfo != null && epgInfo.length > 0 && !TextUtils.isEmpty(epgInfo[0])) {
                return epgInfo[0];
            }
            return "";
        }
        if ("false".equalsIgnoreCase(logoPattern)) {
            return "";
        }
        String[] epgInfo = epgInfo(channelNameReal);
        if (epgInfo != null && epgInfo.length > 1 && !TextUtils.isEmpty(epgInfo[1])) {
            epgTagName = epgInfo[1];
        }
        return logoPattern.replace("{name}", epgTagName);
    }

    /** 无台标时的回退文本：优先频道序号，其次频道名首字。 */
    public static String fallbackText(LiveChannelItem item) {
        if (item == null) return "?";
        if (item.getChannelNum() > 0) return String.valueOf(item.getChannelNum());
        String name = item.getChannelName();
        if (TextUtils.isEmpty(name)) return "?";
        String s = name.trim();
        if (s.isEmpty()) return "?";
        int cp = s.codePointAt(0);
        return new String(Character.toChars(cp));
    }

    private static String baseChannelName(String name) {
        if (name == null) return "";
        String s = name.trim();
        int space = s.indexOf(' ');
        if (space > 0) s = s.substring(0, space);
        return s;
    }

    private static String[] epgInfo(String name) {
        try {
            EpgUtil.init();
            return EpgUtil.getEpgInfo(name);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
