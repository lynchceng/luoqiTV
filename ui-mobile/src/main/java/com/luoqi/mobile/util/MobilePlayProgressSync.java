package com.luoqi.mobile.util;

import android.os.SystemClock;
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
 * - 播放过程中、切源/快搜/暂停/退出时都会更新锚点；
 * - 任意入口（换源、快搜、搜索结果、首页、历史、收藏）打开详情页时，只要片名匹配，
 *   就按集号 → 集名归一化把锚点映射到当前站点的剧集列表，并直接把进度写入目标进度 key，
 *   从而默认续播同一集的同一位置，不再从第一集开始；
 * - 换线路时按「集号优先、集名次之、同索引兜底」定位集数，并把当前进度同步到新线路；
 * - 提供短时写保护窗口，避免新页面恢复失败时的自动播放把已有的正确锚点覆盖掉。
 * 仅用于手机端，不影响 core / ui-tv 原有进度与观看记录。
 */
public final class MobilePlayProgressSync {
    private static final String PREFIX = "mobile_unified_progress_v1_";
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    /** 锚点有效期：30 天。 */
    private static final long ANCHOR_MAX_AGE_MS = 30L * 24 * 3600 * 1000L;
    /** 防止刚切源时新站点 0~几秒的自动播放冲掉已有长进度的时间窗口。 */
    private static final long SMALL_PROGRESS_GUARD_MS = 120000L;
    private static final long SMALL_PROGRESS_THRESHOLD_MS = 5000L;
    private static final long LONG_ANCHOR_THRESHOLD_MS = 60000L;

    private static String suppressTitle = "";
    private static long suppressUntil = 0L;

    public static final class Anchor {
        public int episodeNo = -1;
        public String episodeName = "";
        public long progressMs = 0;
        public int totalEpisodes = 0;
        public long updatedAt = 0;
    }

    private MobilePlayProgressSync() {
    }

    /**
     * 在新详情页恢复锚点期间暂停写入同片名锚点，防止恢复失败时新站点自动播放覆盖原进度。
     * 恢复成功或用户手动选集/拖动后应调用 clearSuppression()。
     */
    public static void suppressWrites(String title, long durationMs) {
        String norm = normalizeTitle(title);
        if (TextUtils.isEmpty(norm) || durationMs <= 0) return;
        suppressTitle = norm;
        suppressUntil = SystemClock.uptimeMillis() + durationMs;
    }

    public static void clearSuppression() {
        suppressTitle = "";
        suppressUntil = 0L;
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

    /** 写入统一锚点（播放中定期、切源/快搜/暂停/退出时调用）。 */
    public static void save(String title, int episodeNo, String episodeName, long progressMs, int totalEpisodes) {
        String norm = normalizeTitle(title);
        if (TextUtils.isEmpty(norm) || progressMs <= 0) return;
        if (norm.equals(suppressTitle) && SystemClock.uptimeMillis() < suppressUntil) return;
        try {
            long now = System.currentTimeMillis();
            Anchor old = load(title);
            // 已有明确观看位置时，忽略刚切换站点产生的 0~几秒自动播放位置
            if (old != null && old.progressMs > LONG_ANCHOR_THRESHOLD_MS
                    && progressMs < SMALL_PROGRESS_THRESHOLD_MS
                    && now - old.updatedAt < SMALL_PROGRESS_GUARD_MS) return;
            JSONObject obj = new JSONObject();
            obj.put("episodeNo", episodeNo);
            obj.put("episodeName", episodeName == null ? "" : episodeName);
            obj.put("progress", progressMs);
            obj.put("total", totalEpisodes);
            obj.put("updatedAt", now);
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

    /**
     * 把统一锚点进度写入目标进度 key（以最近一次实际播放位置为准，覆盖该 key 的旧进度）。
     * VideoView 在 setUrl 时会按 mProgressKey 读取该缓存并自动续播。
     */
    public static void applyProgress(String targetProgressKey, long progressMs) {
        if (TextUtils.isEmpty(targetProgressKey) || progressMs <= 0) return;
        try {
            CacheManager.save(MD5.string2MD5(targetProgressKey), progressMs);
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
