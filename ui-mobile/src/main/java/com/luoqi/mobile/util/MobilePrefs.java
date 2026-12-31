package com.luoqi.mobile.util;

import com.orhanobut.hawk.Hawk;

/**
 * 手机端配置读取兜底：兼容历史版本/接口解析写入的异构类型（如 String "1" 与 Integer 1），
 * 避免 Hawk.get 返回值在调用处强转时抛 ClassCastException 导致设置页/页面异常。
 */
public final class MobilePrefs {
    /** 手机端搜索并发线程数（独立 key，避免影响 TV 端）。 */
    public static final String KEY_SEARCH_THREADS = "mobile_search_threads";
    public static final int DEFAULT_SEARCH_THREADS = 12;

    private MobilePrefs() {
    }

    public static int getInt(String key, int def) {
        try {
            Object value = Hawk.get(key, def);
            if (value instanceof Number) return ((Number) value).intValue();
            if (value instanceof String) {
                String s = ((String) value).trim();
                if (s.isEmpty()) return def;
                try {
                    return Integer.parseInt(s);
                } catch (Throwable ignored) {
                }
                try {
                    return (int) Double.parseDouble(s);
                } catch (Throwable ignored) {
                }
            }
            if (value instanceof Boolean) return ((Boolean) value) ? 1 : 0;
        } catch (Throwable ignored) {
        }
        return def;
    }

    public static long getLong(String key, long def) {
        try {
            Object value = Hawk.get(key, def);
            if (value instanceof Number) return ((Number) value).longValue();
            if (value instanceof String) {
                try {
                    return Long.parseLong(((String) value).trim());
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return def;
    }

    public static float getFloat(String key, float def) {
        try {
            Object value = Hawk.get(key, def);
            if (value instanceof Number) return ((Number) value).floatValue();
            if (value instanceof String) {
                try {
                    return Float.parseFloat(((String) value).trim());
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return def;
    }

    public static boolean getBool(String key, boolean def) {
        try {
            Object value = Hawk.get(key, def);
            if (value instanceof Boolean) return (Boolean) value;
            if (value instanceof Number) return ((Number) value).intValue() != 0;
            if (value instanceof String) {
                String s = ((String) value).trim().toLowerCase();
                if ("true".equals(s) || "1".equals(s) || "yes".equals(s)) return true;
                if ("false".equals(s) || "0".equals(s) || "no".equals(s)) return false;
            }
        } catch (Throwable ignored) {
        }
        return def;
    }

    public static String getString(String key, String def) {
        try {
            Object value = Hawk.get(key, def);
            if (value == null) return def;
            return String.valueOf(value);
        } catch (Throwable ignored) {
        }
        return def;
    }
}
