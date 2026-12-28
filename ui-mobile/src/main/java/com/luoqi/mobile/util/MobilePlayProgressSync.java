package com.luoqi.mobile.util;

import android.text.TextUtils;

import com.github.catvod.crawler.js.Trans;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.CacheManager;
import com.github.tvbox.osc.util.MD5;

import org.json.JSONObject;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 手机端跨站点 / 跨线路统一播放集数与进度锚点。
 *
 * 思路：保留各站点原有的独立进度 key（sourceKey + vodId + playFlag + index + 集名），
 * 同时以「归一化片名」为 key 额外维护一份统一锚点（当前集号、集名、进度毫秒、集总数）。
 * - 换源：changeSource() 记录当前片名作为待消费锚点，新站点详情页加载完成后按集号/集名
 *   映射到新站点剧集列表，并在新站点尚无进度时注入锚点进度，不再从第一集开始。
 * - 换线路：集数匹配升级为「提取集号 → 集名匹配 → 同索引兜底」，解决「第01集」与「01」
 *   格式不一致导致退回第一集的问题。
 * - 只在精确匹配到集数时才注入进度，避免同名作品或集数体系不同导致错位。
 * 仅用于手机端，不影响 core / ui-tv 原有进度与观看记录。
 */
public final class MobilePlayProgressSync {
    private static final String PREFIX = "mobile_unified_progress_v1_";
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    /** 锚点有效期：30 天。 */
    private static final long ANCHOR_MAX_AGE_MS = 30L * 24 * 3600 * 1000L;
    /** 换源会话有效期：5 分钟，避免取消换源后污染下次打开详情页。 */
    private static final long SWITCH_SESSION_MS = 5L * 60 * 1000L;

    private static String pendingTitle = "";
    private static long pendingAt = 0L;

    public static final class Anchor {
        public int episodeNo = -1;
        public String episodeName = "";
        public long progressMs = 0;
        public int totalEpisodes = 0;
        public long updatedAt = 0;
    }

    private MobilePlayProgressSync() {
    }

    /** 开始换源：记录当前片名（归一化），供新站点详情页消费。 */
    public static void beginSourceSwitch(String title) {
        pendingTitle = normalizeTitle(title);
        pendingAt = TextUtils.isEmpty(pendingTitle) ? 0L : System.currentTimeMillis();
    }

    /** 新详情页加载完成后消费一次换源锚点标题。 */
    public static String consumePendingTitle() {
        if (TextUtils.isEmpty(pendingTitle)) return "";
        if (pendingAt <= 0 || System.currentTimeMillis() - pendingAt > SWITCH_SESSION_MS) {
            pendingTitle = "";
            pendingAt = 0L;
            return "";
        }
        String title = pendingTitle;
        pendingTitle = "";
        pendingAt = 0L;
        return title;
    }

    /** 片名归一化：繁简统一 + 只保留字母数字并转小写，去除空格/标点/符号差异。 */
    public static String normalizeTitle(String title) {
        if (title == null) return "";
        String s = Trans.t2s(title);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }

    private static String anchorKey(String normalizedTitle) {
        return PREFIX + MD5.string2MD5(normalizedTitle);
    }

    /** 写入统一锚点（播放进度保存时同步调用）。 */
    public static void save(String title, int episodeNo, String episodeName, long progressMs, int totalEpisodes) {
        String norm = normalizeTitle(title);
        if (TextUtils.isEmpty(norm) || progressMs <= 0) return;
        try {
            JSONObject obj = new JSONObject();
            obj.put("episodeNo", episodeNo);
            obj.put("episodeName", episodeName == null ? "" : episodeName);
            obj.put("progress", progressMs);
            obj.put("total", totalEpisodes);
            obj.put("updatedAt", System.currentTimeMillis());
            CacheManager.save(anchorKey(norm), obj.toString());
        } catch (Throwable ignored) {
        }
    }

    /** 读取统一锚点（过期返回 null）。 */
    public static Anchor load(String title) {
        String norm = normalizeTitle(title);
        if (TextUtils.isEmpty(norm)) return null;
        try {
            Object raw = CacheManager.getCache(anchorKey(norm));
            if (!(raw instanceof String)) return null;
            JSONObject obj = new JSONObject((String) raw);
            Anchor anchor = new Anchor();
            anchor.episodeNo = obj.optInt("episodeNo", -1);
            anchor.episodeName = obj.optString("episodeName", "");
            anchor.progressMs = obj.optLong("progress", 0);
            anchor.totalEpisodes = obj.optInt("total", 0);
            anchor.updatedAt = obj.optLong("updatedAt", 0);
            if (anchor.updatedAt > 0 && System.currentTimeMillis() - anchor.updatedAt > ANCHOR_MAX_AGE_MS) return null;
            return anchor;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 从剧集名中提取集号（如「第01集」「01」「EP12」→ 1/1/12），无数字返回 -1。 */
    public static int extractEpisodeNumber(String name) {
        if (TextUtils.isEmpty(name)) return -1;
        Matcher matcher = NUMBER.matcher(name);
        if (!matcher.find()) return -1;
        try {
            return Integer.parseInt(matcher.group());
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** 根据当前剧集列表、索引和播放位置构造锚点（换线路时即时映射用）。 */
    public static Anchor fromCurrent(List<VodInfo.VodSeries> series, int index, long progressMs) {
        Anchor anchor = new Anchor();
        if (series != null) {
            anchor.totalEpisodes = series.size();
            if (index >= 0 && index < series.size()) {
                String name = series.get(index).name;
                anchor.episodeName = name == null ? "" : name;
                anchor.episodeNo = extractEpisodeNumber(anchor.episodeName);
            }
        }
        anchor.progressMs = Math.max(0, progressMs);
        anchor.updatedAt = System.currentTimeMillis();
        return anchor;
    }

    /** 在目标剧集列表中定位与锚点精确对应的集数；找不到返回 -1（不做兜底）。 */
    public static int findExactEpisodeIndex(List<VodInfo.VodSeries> target, Anchor anchor) {
        if (target == null || target.isEmpty() || anchor == null) return -1;
        if (anchor.episodeNo > 0) {
            for (int i = 0; i < target.size(); i++) {
                if (anchor.episodeNo == extractEpisodeNumber(target.get(i).name)) return i;
            }
        }
        if (!TextUtils.isEmpty(anchor.episodeName)) {
            String norm = normalizeEpisodeName(anchor.episodeName);
            if (!TextUtils.isEmpty(norm)) {
                for (int i = 0; i < target.size(); i++) {
                    if (norm.equals(normalizeEpisodeName(target.get(i).name))) return i;
                }
            }
        }
        return -1;
    }

    /** 在目标剧集列表中定位与锚点对应的集数；精确匹配不到时退回 fallbackIndex。 */
    public static int findEpisodeIndex(List<VodInfo.VodSeries> target, Anchor anchor, int fallbackIndex) {
        if (target == null || target.isEmpty()) return 0;
        int exact = findExactEpisodeIndex(target, anchor);
        if (exact >= 0) return exact;
        return Math.min(Math.max(fallbackIndex, 0), target.size() - 1);
    }

    /** 判断目标索引是否与锚点精确对应（集号一致或集名归一化一致）。 */
    public static boolean isExactMatch(List<VodInfo.VodSeries> target, int targetIndex, Anchor anchor) {
        if (target == null || targetIndex < 0 || targetIndex >= target.size() || anchor == null) return false;
        return findExactEpisodeIndex(target, anchor) == targetIndex;
    }

    /** 换源片名一致性校验：归一化后相等，或较短一方（至少 2 个字符）被另一方包含。 */
    public static boolean titlesMatch(String pendingNormalized, String title) {
        String a = pendingNormalized == null ? "" : pendingNormalized.trim();
        String b = normalizeTitle(title);
        if (TextUtils.isEmpty(a) || TextUtils.isEmpty(b)) return false;
        if (a.equals(b)) return true;
        String shortOne = a.length() <= b.length() ? a : b;
        String longOne = a.length() <= b.length() ? b : a;
        return shortOne.length() >= 2 && longOne.contains(shortOne);
    }

    /** 仅当目标进度 key 尚无进度时，把锚点进度注入进去，避免覆盖用户在该站点已有的进度。 */
    public static void applyProgress(String targetProgressKey, long progressMs) {
        if (TextUtils.isEmpty(targetProgressKey) || progressMs <= 0) return;
        try {
            String cacheKey = MD5.string2MD5(targetProgressKey);
            Object existing = CacheManager.getCache(cacheKey);
            if (existing instanceof Number && ((Number) existing).longValue() > 0) return;
            CacheManager.save(cacheKey, progressMs);
        } catch (Throwable ignored) {
        }
    }

    private static String normalizeEpisodeName(String name) {
        if (name == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }
}
