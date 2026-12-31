package com.luoqi.mobile.util;

import android.text.TextUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 手机端弹幕片名清洗与候选词：移植 CatTV DanmuMatches 的归一化策略，
 * 在 ui-mobile 内对 core DanmakuApi 的原始片名做多候选重试，不改动 TV 端与 core。
 */
public final class MobileDanmuQuery {
    private static final Pattern INVISIBLE = Pattern.compile("[\\u200B-\\u200F\\u2060\\uFEFF\\u00AD]");
    private static final Pattern YEAR = Pattern.compile("[\\[(（【]\\s*((?:19|20)\\d{2})\\s*[\\])）】]");
    private static final Pattern SEASON = Pattern.compile("(?i)第\\s*([零〇一二两兩三四五六七八九十百\\d]+)\\s*季|S(\\d+)(?=E|\\b)");
    private static final Pattern PROVIDER = Pattern.compile("(?:【[^】]+】(?:\\s*from\\s+.*)?|\\s+from\\s+.*)$");
    private static final Pattern QUALITY = Pattern.compile(
            "(?i)(?:[48]K|2160P|1080[PI]|720P|HDR10[+]?|HDR|UHD|HD|HEVC|H\\.?265|蓝光|超清|高清|杜比视界|完结|更新至\\d+集)");
    private static final Pattern BRACKET_TAG = Pattern.compile("[\\[(（【]\\s*(?:" + QUALITY.pattern() + ")\\s*[\\])）】]");
    private static final Pattern TAIL_TAG = Pattern.compile("(?i)(?:[\\s|·._-]+(?:" + QUALITY.pattern() + "))+$");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private MobileDanmuQuery() {
    }

    /** 去掉平台/来源前缀，例如「【某站】xxx from 某站」→「xxx」。 */
    public static String seriesTitle(String name) {
        if (TextUtils.isEmpty(name)) return "";
        String result = PROVIDER.matcher(name).replaceAll("").trim();
        return result.isEmpty() ? name.trim() : result;
    }

    /** 去掉年份、画质标签与不可见字符，与 CatTV DanmuMatches.queryTitle 对齐。 */
    public static String queryTitle(String title) {
        if (TextUtils.isEmpty(title)) return "";
        String result = INVISIBLE.matcher(title).replaceAll("");
        result = YEAR.matcher(result).replaceAll(" ");
        result = BRACKET_TAG.matcher(result).replaceAll(" ");
        result = result.trim();
        result = TAIL_TAG.matcher(result).replaceAll("").trim();
        result = SPACES.matcher(result).replaceAll(" ").trim();
        return result.isEmpty() ? title.trim() : result;
    }

    /** 在 queryTitle 基础上再去掉季号后缀，例如「某某 第二季」→「某某」。 */
    public static String withoutSeason(String value) {
        String cleaned = queryTitle(value);
        return SEASON.matcher(cleaned).replaceAll("").trim();
    }

    /** 按顺序生成弹幕查询候选片名（清洗原名 → 去季名 → 原始去前缀名 → 原始名）。 */
    public static List<String> candidates(String name) {
        LinkedHashSet<String> set = new LinkedHashSet<String>();
        String raw = name == null ? "" : name.trim();
        if (raw.isEmpty()) return new ArrayList<String>();
        String base = seriesTitle(raw);
        add(set, queryTitle(base));
        add(set, withoutSeason(base));
        add(set, base);
        add(set, raw);
        return new ArrayList<String>(set);
    }

    private static void add(LinkedHashSet<String> set, String value) {
        if (!TextUtils.isEmpty(value)) set.add(value);
    }

    /** 把选集名规整为弹幕接口更易命中的形式（如「第01集」→「第1集」）。 */
    public static String episodeLabel(String episode) {
        if (TextUtils.isEmpty(episode)) return "";
        String text = SPACES.matcher(episode.trim()).replaceAll(" ");
        Matcher m = Pattern.compile("第\\s*0*(\\d+)\\s*集").matcher(text);
        if (m.find()) return "第" + Integer.parseInt(m.group(1)) + "集";
        return text;
    }
}
