package com.luoqi.mobile.util;

import android.os.SystemClock;
import android.text.TextUtils;

import com.github.catvod.crawler.js.Trans;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.CacheManager;
import com.github.tvbox.osc.util.MD5;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 手机端统一播放进度锚点（不区分电影 / 电视剧 / 综艺等类型）。
 *
 * 把站点返回的每一条剧集/清晰度/期数选项统一视为「播放项」(VodSeries)，
 * 锚点只记录「归一化片名 + 年份 + 当前播放项名称 + 位置比例 + 播放毫秒」，
 * 不保存也不推断「集号」，从根本上避免把 4K、年份、季号、日期误当集号。
 *
 * 跨站点 / 换线路定位采用通用打分：
 *   完全同名(100) > 明确序号一致(80) > 名称包含(70/60) > 按原列表位置比例兜底；
 * 单选项列表直接命中，因此电影(HD高清→标清)、综艺(第12期→日期)、剧集都走同一条规则。
 *
 * 仅用于手机端，不影响 core / ui-tv 原有进度与观看记录。
 */
public final class MobilePlayProgressSync {
    private static final String PREFIX = "mobile_unified_progress_v1_";
    private static final Pattern DATE_LABEL = Pattern.compile(
            "(19|20)\\d{2}[-./年]\\d{1,2}[-./月]\\d{1,2}|\\d{1,2}月\\d{1,2}日");
    private static final Pattern EPISODE_LABEL = Pattern.compile(
            "(?i)(?:第|ep|e)\\s?(\\d{1,4})\\s?(?:季|集|话|期|部)");
    private static final Pattern EP_CODE = Pattern.compile("(?i)(?:ep|e)\\s?(\\d{1,4})");
    private static final Pattern PURE_NUMBER = Pattern.compile("^[\\s\\-._]*(\\d{1,4})[\\s\\-._]*$");
    private static final Pattern YEAR = Pattern.compile("\\b(19|20)\\d{2}\\b");
    private static final Pattern RESOLUTION = Pattern.compile(
            "(?i)2160p|1080p|720p|480p|4k|h26[45]|x26[45]|mp4|hdr|dolby|\\bhd\\b|\\bsd\\b");
    private static final Pattern BRACKET = Pattern.compile("[\\[\\(【][^\\]\\)】]*[\\]\\)】]");

    /** 锚点有效期：30 天。 */
    private static final long ANCHOR_MAX_AGE_MS = 30L * 24 * 3600 * 1000L;
    /** 防止刚切源时新站点 0~几秒的自动播放冲掉已有长进度的时间窗口。 */
    private static final long SMALL_PROGRESS_GUARD_MS = 120000L;
    private static final long SMALL_PROGRESS_THRESHOLD_MS = 5000L;
    private static final long LONG_ANCHOR_THRESHOLD_MS = 60000L;

    private static String suppressTitle = "";
    private static long suppressUntil = 0L;

    public static final class Anchor {
        public String itemName = "";
        public String itemKey = "";
        public int itemIndex = -1;
        public int itemTotal = 0;
        public long position = 0;
        public long duration = 0;
        public int year = 0;
        public long updatedAt = 0;
    }

    private MobilePlayProgressSync() {
    }

    /** 在新详情页恢复锚点期间暂停写入同片名锚点，防止恢复失败时新站点自动播放覆盖原进度。 */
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

    /** 片名归一化：繁简统一 + 只保留字母数字并转小写。 */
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

    /** 播放项名称归一化：繁简统一 + 只保留字母数字并转小写。 */
    public static String normalizeItemName(String name) {
        return normalizeTitle(name);
    }

    private static String anchorKey(String normalizedTitle) {
        return PREFIX + MD5.string2MD5(normalizedTitle);
    }

    /** 写入统一锚点（播放中定期、切源/快搜/暂停/退出时调用）。 */
    public static void save(String title, int year, String itemName, int itemIndex,
                            int itemTotal, long positionMs, long durationMs) {
        String norm = normalizeTitle(title);
        if (TextUtils.isEmpty(norm) || positionMs <= 0) return;
        if (norm.equals(suppressTitle) && SystemClock.uptimeMillis() < suppressUntil) return;
        try {
            long now = System.currentTimeMillis();
            Anchor old = load(title);
            // 已有明确观看位置时，忽略刚切换站点产生的 0~几秒自动播放位置
            if (old != null && old.position > LONG_ANCHOR_THRESHOLD_MS
                    && positionMs < SMALL_PROGRESS_THRESHOLD_MS
                    && now - old.updatedAt < SMALL_PROGRESS_GUARD_MS) return;
            JSONObject obj = new JSONObject();
            obj.put("itemName", itemName == null ? "" : itemName);
            obj.put("itemKey", normalizeItemName(itemName));
            obj.put("itemIndex", itemIndex);
            obj.put("itemTotal", itemTotal);
            obj.put("position", positionMs);
            obj.put("duration", Math.max(0, durationMs));
            obj.put("year", year);
            obj.put("updatedAt", now);
            CacheManager.save(anchorKey(norm), obj.toString());
        } catch (Throwable ignored) {
        }
    }

    /** 读取统一锚点，兼容早期版本使用 episodeName / progress 字段保存的数据。 */
    public static Anchor load(String title) {
        String norm = normalizeTitle(title);
        if (TextUtils.isEmpty(norm)) return null;
        try {
            Object raw = CacheManager.getCache(anchorKey(norm));
            if (!(raw instanceof String)) return null;
            JSONObject obj = new JSONObject((String) raw);
            Anchor anchor = new Anchor();
            anchor.itemName = obj.optString("itemName", obj.optString("episodeName", ""));
            anchor.itemKey = obj.optString("itemKey", normalizeItemName(anchor.itemName));
            anchor.itemIndex = obj.optInt("itemIndex", -1);
            anchor.itemTotal = obj.optInt("itemTotal", obj.optInt("total", 0));
            anchor.position = obj.optLong("position", obj.optLong("progress", 0));
            anchor.duration = obj.optLong("duration", 0);
            anchor.year = obj.optInt("year", 0);
            anchor.updatedAt = obj.optLong("updatedAt", 0);
            if (anchor.position <= 0) return null;
            if (anchor.updatedAt > 0 && System.currentTimeMillis() - anchor.updatedAt > ANCHOR_MAX_AGE_MS) return null;
            return anchor;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 从当前播放项构造锚点（换线路时即时映射用）。 */
    public static Anchor fromCurrent(List<VodInfo.VodSeries> series, int index,
                                     long positionMs, long durationMs) {
        Anchor anchor = new Anchor();
        anchor.itemTotal = series == null ? 0 : series.size();
        anchor.itemIndex = index;
        if (series != null && index >= 0 && index < series.size()) {
            VodInfo.VodSeries item = series.get(index);
            anchor.itemName = item == null || item.name == null ? "" : item.name;
        }
        anchor.itemKey = normalizeItemName(anchor.itemName);
        anchor.position = Math.max(0, positionMs);
        anchor.duration = Math.max(0, durationMs);
        anchor.updatedAt = System.currentTimeMillis();
        return anchor;
    }

    /**
     * 两个播放项名称的通用相似度打分（不区分内容类型）：
     * 完全一致 100 > 明确序号一致 80 > 包含关系 70/60 > 0。
     */
    public static int matchScore(String anchorName, String targetName) {
        String ka = normalizeItemName(anchorName);
        String kb = normalizeItemName(targetName);
        if (TextUtils.isEmpty(ka) || TextUtils.isEmpty(kb)) return 0;
        if (ka.equals(kb)) return 100;
        int na = extractExplicitNumber(anchorName);
        int nb = extractExplicitNumber(targetName);
        if (na > 0 && na == nb) return 80;
        if (na <= 0 && nb <= 0) {
            if (ka.length() >= 2 && kb.contains(ka)) return 70;
            if (kb.length() >= 2 && ka.contains(kb)) return 60;
        }
        return 0;
    }

    /** 在目标列表中定位最匹配的播放项；无名称匹配时按原列表位置比例兜底。 */
    public static int findBestItemIndex(List<VodInfo.VodSeries> target, Anchor anchor, int fallbackIndex) {
        if (target == null || target.isEmpty()) return -1;
        if (target.size() == 1) return 0;
        if (anchor == null) return clamp(fallbackIndex, target.size());
        int bestIndex = -1;
        int bestScore = 0;
        for (int i = 0; i < target.size(); i++) {
            VodInfo.VodSeries item = target.get(i);
            int score = matchScore(anchor.itemName, item == null ? "" : item.name);
            if (score > bestScore) {
                bestScore = score;
                bestIndex = i;
            }
        }
        if (bestIndex >= 0) return bestIndex;
        if (anchor.itemTotal > 0 && anchor.itemIndex >= 0) {
            double ratio = (double) anchor.itemIndex / Math.max(1, anchor.itemTotal - 1);
            return clamp((int) Math.round(ratio * (target.size() - 1)), target.size());
        }
        return clamp(fallbackIndex, target.size());
    }

    /**
     * 提取「明确序号」，只认第X集/话/期/季、EPX 或纯数字；
     * 年份、日期、分辨率(4K/1080P)、非独立数字(花絮01)一律返回 -1，避免错配。
     */
    public static int extractExplicitNumber(String name) {
        if (TextUtils.isEmpty(name)) return -1;
        String text = name.trim();
        if (DATE_LABEL.matcher(text).find()) return -1;
        text = BRACKET.matcher(text).replaceAll("");
        text = YEAR.matcher(text).replaceAll("");
        text = RESOLUTION.matcher(text).replaceAll("").toLowerCase(Locale.ROOT);
        Matcher label = EPISODE_LABEL.matcher(text);
        int last = -1;
        while (label.find()) {
            try {
                last = Integer.parseInt(label.group(1));
            } catch (Throwable ignored) {
            }
        }
        if (last > 0) return last;
        Matcher code = EP_CODE.matcher(text);
        if (code.find()) {
            try {
                return Integer.parseInt(code.group(1));
            } catch (Throwable ignored) {
            }
        }
        Matcher pure = PURE_NUMBER.matcher(text);
        if (pure.matches()) {
            try {
                return Integer.parseInt(pure.group(1));
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    /**
     * 把锚点进度写入目标进度 key（以最近一次实际播放位置为准，覆盖该 key 的旧进度）。
     * VideoView 在 setUrl 时会按 mProgressKey 读取该缓存并自动续播。
     */
    public static void applyProgress(String targetProgressKey, long positionMs) {
        if (TextUtils.isEmpty(targetProgressKey) || positionMs <= 0) return;
        try {
            CacheManager.save(MD5.string2MD5(targetProgressKey), positionMs);
        } catch (Throwable ignored) {
        }
    }

    private static int clamp(int index, int size) {
        return Math.max(0, Math.min(index, size - 1));
    }
}
