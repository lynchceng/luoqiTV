package com.luoqi.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import com.github.tvbox.osc.ui.activity.DetailActivity;
import com.github.tvbox.osc.ui.activity.HomeActivity;
import com.github.tvbox.osc.ui.activity.SearchActivity;
import com.luoqi.core.DeviceMode;
import com.luoqi.core.RouterIntent;
import com.luoqi.mobile.ui.MobileDetailActivity;
import com.luoqi.mobile.ui.MobileMainActivity;
import com.luoqi.mobile.ui.MobileSearchActivity;

/**
 * 壳工程统一入口（LAUNCHER + LEANBACK_LAUNCHER）。
 * 不做任何界面，只根据设备形态和路由参数把用户送进 TV 端或手机端的对应页面。
 */
public class RouterActivity extends Activity {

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

        Intent target;
        if (DeviceMode.isTv(this)) {
            target = buildTvIntent(route, id, sourceKey, title, pic);
        } else {
            target = buildMobileIntent(route, id, sourceKey, title, pic);
        }
        int flags = 0;
        if (intent != null) flags = intent.getFlags();
        if ((flags & Intent.FLAG_ACTIVITY_NEW_TASK) != 0) {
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
            Intent intent = new Intent(this, DetailActivity.class);
            intent.putExtra("id", id);
            intent.putExtra("sourceKey", sourceKey);
            intent.putExtra("title", title);
            intent.putExtra("picture", pic);
            return intent;
        }
        if (RouterIntent.ROUTE_SEARCH.equals(route)) {
            Intent intent = new Intent(this, SearchActivity.class);
            intent.putExtra("title", title);
            return intent;
        }
        return new Intent(this, HomeActivity.class);
    }

    private Intent buildMobileIntent(String route, String id, String sourceKey, String title, String pic) {
        if (RouterIntent.ROUTE_DETAIL.equals(route)) {
            return MobileDetailActivity.createIntent(this, sourceKey, id, title, pic);
        }
        if (RouterIntent.ROUTE_SEARCH.equals(route)) {
            return MobileSearchActivity.createIntent(this, title);
        }
        if (RouterIntent.ROUTE_LIVE.equals(route)) {
            return MobileMainActivity.createIntent(this, MobileMainActivity.TAB_LIVE);
        }
        if (RouterIntent.ROUTE_SETTINGS.equals(route)) {
            return MobileMainActivity.createIntent(this, MobileMainActivity.TAB_SETTINGS);
        }
        return MobileMainActivity.createIntent(this, MobileMainActivity.TAB_HOME);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
