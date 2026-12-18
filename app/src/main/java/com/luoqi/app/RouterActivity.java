package com.luoqi.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import com.luoqi.core.RouterIntent;

/**
 * 壳工程统一入口（LAUNCHER + LEANBACK_LAUNCHER）。
 * 不做任何界面，只根据 APK 的端形态（tv / mobile flavor）把用户送进 TV 端或手机端的对应页面。
 *
 * 注意：本类不能直接 import ui-tv / ui-mobile 里的 Activity 类，
 * 因为 TV 版 APK 不含 ui-mobile、手机版 APK 不含 ui-tv，这里统一用类名字符串拉起。
 */
public class RouterActivity extends Activity {

    // TV 端页面（ui-tv 模块）
    private static final String TV_HOME = "com.github.tvbox.osc.ui.activity.HomeActivity";
    private static final String TV_DETAIL = "com.github.tvbox.osc.ui.activity.DetailActivity";
    private static final String TV_SEARCH = "com.github.tvbox.osc.ui.activity.SearchActivity";

    // 手机端页面（ui-mobile 模块）
    private static final String MOBILE_MAIN = "com.luoqi.mobile.ui.MobileMainActivity";
    private static final String MOBILE_DETAIL = "com.luoqi.mobile.ui.MobileDetailActivity";
    private static final String MOBILE_SEARCH = "com.luoqi.mobile.ui.MobileSearchActivity";

    // 手机端主页底部 Tab 常量（与 MobileMainActivity 保持一致）
    private static final String MOBILE_EXTRA_TAB = "mobile_tab";
    private static final int MOBILE_TAB_HOME = 0;
    private static final int MOBILE_TAB_LIVE = 1;
    private static final int MOBILE_TAB_SETTINGS = 4;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        String route = intent == null ? null : intent.getStringExtra(RouterIntent.EXTRA_ROUTE);
        if (route == null || route.isEmpty()) route = RouterIntent.ROUTE_HOME;
        String id = safe(intent == null ? null : intent.getStringExtra(RouterIntent.EXTRA_ID));
        String sourceKey = safe(intent == null ? null : intent.getStringExtra(RouterIntent.EXTRA_SOURCE_KEY));
        String title = safe(intent == null ? null : intent.getStringExtra(RouterIntent.EXTRA_TITLE));
        String pic = safe(intent == null ? null : intent.getStringExtra(RouterIntent.EXTRA_PIC));

        boolean tvBuild = "tv".equals(BuildConfig.DEVICE_MODE);
        Intent target = tvBuild
                ? buildTvIntent(route, id, sourceKey, title, pic)
                : buildMobileIntent(route, id, sourceKey, title, pic);

        if (intent != null && (intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0) {
            target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        if (RouterIntent.ROUTE_DETAIL.equals(route) || RouterIntent.ROUTE_SEARCH.equals(route)) {
            target.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        }
        startActivity(target);
        finish();
    }

    private Intent buildTvIntent(String route, String id, String sourceKey, String title, String pic) {
        if (RouterIntent.ROUTE_DETAIL.equals(route)) {
            Intent intent = new Intent();
            intent.setClassName(this, TV_DETAIL);
            intent.putExtra("id", id);
            intent.putExtra("sourceKey", sourceKey);
            intent.putExtra("title", title);
            intent.putExtra("picture", pic);
            return intent;
        }
        if (RouterIntent.ROUTE_SEARCH.equals(route)) {
            Intent intent = new Intent();
            intent.setClassName(this, TV_SEARCH);
            intent.putExtra("title", title);
            return intent;
        }
        Intent intent = new Intent();
        intent.setClassName(this, TV_HOME);
        return intent;
    }

    private Intent buildMobileIntent(String route, String id, String sourceKey, String title, String pic) {
        if (RouterIntent.ROUTE_DETAIL.equals(route)) {
            Intent intent = new Intent();
            intent.setClassName(this, MOBILE_DETAIL);
            intent.putExtra("source_key", sourceKey);
            intent.putExtra("id", id);
            intent.putExtra("title", title);
            intent.putExtra("pic", pic);
            return intent;
        }
        if (RouterIntent.ROUTE_SEARCH.equals(route)) {
            Intent intent = new Intent();
            intent.setClassName(this, MOBILE_SEARCH);
            intent.putExtra("title", title);
            return intent;
        }
        int tab = MOBILE_TAB_HOME;
        if (RouterIntent.ROUTE_LIVE.equals(route)) {
            tab = MOBILE_TAB_LIVE;
        } else if (RouterIntent.ROUTE_SETTINGS.equals(route)) {
            tab = MOBILE_TAB_SETTINGS;
        }
        Intent intent = new Intent();
        intent.setClassName(this, MOBILE_MAIN);
        intent.putExtra(MOBILE_EXTRA_TAB, tab);
        return intent;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
