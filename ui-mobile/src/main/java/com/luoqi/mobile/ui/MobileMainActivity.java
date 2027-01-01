package com.luoqi.mobile.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;

import com.luoqi.mobile.R;
import com.luoqi.mobile.util.MobileFullscreenHost;
import com.luoqi.mobile.util.MobileUi;
import com.luoqi.mobile.ui.fragment.MobileCollectFragment;
import com.luoqi.mobile.ui.fragment.MobileHistoryFragment;
import com.luoqi.mobile.ui.fragment.MobileHomeFragment;
import com.luoqi.mobile.ui.fragment.MobileLiveFragment;
import com.luoqi.mobile.ui.fragment.MobileSettingsFragment;

/**
 * 手机端主界面：单 Activity + 底部固定 5 个按钮（主页 / 直播 / 历史 / 收藏 / 设置）。
 */
public class MobileMainActivity extends BaseMobileActivity {
    public static final int TAB_HOME = 0;
    public static final int TAB_LIVE = 1;
    public static final int TAB_HISTORY = 2;
    public static final int TAB_COLLECT = 3;
    public static final int TAB_SETTINGS = 4;

    private static final String EXTRA_TAB = "mobile_tab";
    private static final String STATE_TAB = "state_tab";
    private static final int TAB_COUNT = 5;
    private static final long DOUBLE_BACK_INTERVAL = 2000L;

    private static final String[] TAGS = {"mobile_home", "mobile_live", "mobile_history", "mobile_collect", "mobile_settings"};
    private static final int[] NAV_IDS = {R.id.nav_home, R.id.nav_live, R.id.nav_history, R.id.nav_collect, R.id.nav_settings};
    private static final int[] ICON_IDS = {R.id.iv_home, R.id.iv_live, R.id.iv_history, R.id.iv_collect, R.id.iv_settings};
    private static final int[] LABEL_IDS = {R.id.tv_home, R.id.tv_live, R.id.tv_history, R.id.tv_collect, R.id.tv_settings};

    private final Fragment[] fragments = new Fragment[TAB_COUNT];
    private int currentTab = -1;
    private boolean activityResumed = false;
    private long lastBackPressAt = 0L;

    public static Intent createIntent(Context context, int tab) {
        Intent intent = new Intent(context, MobileMainActivity.class);
        intent.putExtra(EXTRA_TAB, tab);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mobile_main);
        initNav();
        if (savedInstanceState != null) {
            currentTab = savedInstanceState.getInt(STATE_TAB, TAB_HOME);
            for (int i = 0; i < TAB_COUNT; i++) {
                fragments[i] = getSupportFragmentManager().findFragmentByTag(TAGS[i]);
            }
            if (currentTab < 0 || currentTab >= TAB_COUNT || fragments[currentTab] == null) {
                currentTab = -1;
                selectTab(clampTab(getIntent().getIntExtra(EXTRA_TAB, TAB_HOME)));
            } else {
                updateNav();
            }
        } else {
            selectTab(clampTab(getIntent().getIntExtra(EXTRA_TAB, TAB_HOME)));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        MobileUi.resetWindowTransform(this);
        MobileFullscreenHost host = MobileFullscreenHost.peek(this);
        if (host != null && host.isFullscreen()) host.restoreAfterResume(this);
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        super.onPause();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        MobileUi.resetWindowTransform(this);
        // 锁屏/熄屏期间系统上报的方向变化不能触发全屏自动收起或展开
        if (!activityResumed || !isScreenInteractive()) return;
        if (currentTab == TAB_LIVE && fragments[TAB_LIVE] instanceof MobileLiveFragment) {
            ((MobileLiveFragment) fragments[TAB_LIVE]).handleRotation(newConfig.orientation);
        }
    }

    private boolean isScreenInteractive() {
        try {
            android.os.PowerManager pm =
                    (android.os.PowerManager) getSystemService(android.content.Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable ignored) {
            return true;
        }
    }

    @Override
    protected void onDestroy() {
        MobileFullscreenHost host = MobileFullscreenHost.peek(this);
        if (host != null) host.abort();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        setIntent(intent);
        if (intent.hasExtra(EXTRA_TAB)) {
            selectTab(clampTab(intent.getIntExtra(EXTRA_TAB, TAB_HOME)));
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, currentTab < 0 ? TAB_HOME : currentTab);
    }

    private int clampTab(int tab) {
        if (tab < 0 || tab >= TAB_COUNT) return TAB_HOME;
        return tab;
    }

    private void initNav() {
        for (int i = 0; i < TAB_COUNT; i++) {
            final int index = i;
            View nav = findViewById(NAV_IDS[i]);
            if (nav != null) {
                nav.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        selectTab(index);
                    }
                });
            }
        }
    }

    /** 供设置页在切换接口 / 线路 / 首页数据源后自动切回首页。 */
    public void selectHomeTab() {
        selectTab(TAB_HOME);
    }

    private void selectTab(int tab) {
        if (tab < 0 || tab >= TAB_COUNT) return;
        if (tab == currentTab) return;
        FragmentTransaction transaction = getSupportFragmentManager().beginTransaction();
        if (currentTab >= 0 && fragments[currentTab] != null) {
            transaction.hide(fragments[currentTab]);
        }
        Fragment target = fragments[tab];
        if (target == null) {
            target = createFragment(tab);
            fragments[tab] = target;
            transaction.add(R.id.fragment_container, target, TAGS[tab]);
        } else {
            transaction.show(target);
        }
        transaction.commitAllowingStateLoss();
        currentTab = tab;
        lastBackPressAt = 0L;
        updateNav();
    }

    private Fragment createFragment(int tab) {
        switch (tab) {
            case TAB_LIVE:
                return new MobileLiveFragment();
            case TAB_HISTORY:
                return new MobileHistoryFragment();
            case TAB_COLLECT:
                return new MobileCollectFragment();
            case TAB_SETTINGS:
                return new MobileSettingsFragment();
            case TAB_HOME:
            default:
                return new MobileHomeFragment();
        }
    }

    private void updateNav() {
        int selectedIconColor = ContextCompat.getColor(this, R.color.mobile_primary);
        int selectedTextColor = ContextCompat.getColor(this, R.color.mobile_primary);
        int normalColor = ContextCompat.getColor(this, R.color.mobile_nav_unselected);
        for (int i = 0; i < TAB_COUNT; i++) {
            boolean selected = i == currentTab;
            ImageView icon = findViewById(ICON_IDS[i]);
            if (icon != null) {
                icon.setColorFilter(selected ? selectedIconColor : normalColor);
                icon.setBackgroundResource(selected ? R.drawable.mobile_bg_nav_pill : 0);
            }
            TextView label = findViewById(LABEL_IDS[i]);
            if (label != null) {
                label.setTextColor(selected ? selectedTextColor : normalColor);
                label.setTypeface(null, Typeface.NORMAL);
            }
        }
    }

    @Override
    public void onBackPressed() {
        // 单 Activity 内全屏时优先收起全屏，不退出主页或切换 Tab
        MobileFullscreenHost host = MobileFullscreenHost.peek(this);
        if (host != null && host.isFullscreen()) {
            if (currentTab == TAB_LIVE && fragments[TAB_LIVE] instanceof MobileLiveFragment
                    && ((MobileLiveFragment) fragments[TAB_LIVE]).handleBackPressed()) {
                return;
            }
            host.exit(null);
            return;
        }
        // 先交给当前 Tab 内部处理（例如设置二级页返回一级设置页）
        if (currentTab >= 0 && currentTab < TAB_COUNT && fragments[currentTab] != null) {
            Fragment current = fragments[currentTab];
            if (current instanceof MobileSettingsFragment
                    && ((MobileSettingsFragment) current).handleBackPressed()) {
                return;
            }
        }
        // 首页 / 直播 / 历史 / 收藏 / 设置：第一次返回提示，2 秒内再按一次退出 APP
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastBackPressAt <= DOUBLE_BACK_INTERVAL) {
            lastBackPressAt = 0L;
            super.onBackPressed();
            return;
        }
        lastBackPressAt = now;
        MobileUi.toast(this, "再按一次返回键退出");
    }
}
