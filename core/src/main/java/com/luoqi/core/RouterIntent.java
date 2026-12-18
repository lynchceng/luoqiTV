package com.luoqi.core;

import android.content.Context;
import android.content.Intent;

/**
 * 壳工程 RouterActivity 的统一入口。
 * 共享层（core）不直接依赖任何 TV/手机 Activity，只通过类名字符串拉起 RouterActivity，
 * 由 RouterActivity 根据设备形态分发到对应的 UI 模块。
 */
public final class RouterIntent {
    public static final String ROUTER_CLASS = "com.luoqi.app.RouterActivity";

    public static final String ROUTE_HOME = "home";
    public static final String ROUTE_DETAIL = "detail";
    public static final String ROUTE_SEARCH = "search";
    public static final String ROUTE_LIVE = "live";
    public static final String ROUTE_SETTINGS = "settings";

    public static final String EXTRA_ROUTE = "router_route";
    public static final String EXTRA_SOURCE_KEY = "router_source_key";
    public static final String EXTRA_ID = "router_id";
    public static final String EXTRA_TITLE = "router_title";
    public static final String EXTRA_PIC = "router_pic";

    private RouterIntent() {
    }

    private static Intent base(Context context, String route) {
        Intent intent = new Intent();
        intent.setClassName(context.getPackageName(), ROUTER_CLASS);
        intent.putExtra(EXTRA_ROUTE, route);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    public static Intent home(Context context) {
        return base(context, ROUTE_HOME);
    }

    public static Intent live(Context context) {
        return base(context, ROUTE_LIVE);
    }

    public static Intent search(Context context, String title) {
        Intent intent = base(context, ROUTE_SEARCH);
        intent.putExtra(EXTRA_TITLE, title);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    public static Intent detail(Context context, String sourceKey, String id, String title, String pic) {
        Intent intent = base(context, ROUTE_DETAIL);
        intent.putExtra(EXTRA_SOURCE_KEY, sourceKey);
        intent.putExtra(EXTRA_ID, id);
        intent.putExtra(EXTRA_TITLE, title);
        intent.putExtra(EXTRA_PIC, pic);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    public static void openDetail(Context context, String sourceKey, String id, String title, String pic) {
        if (context == null) return;
        context.startActivity(detail(context, sourceKey, id, title, pic));
    }

    public static void openSearch(Context context, String title) {
        if (context == null) return;
        context.startActivity(search(context, title));
    }
}
