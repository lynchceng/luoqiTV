package com.luoqi.mobile.ui.fragment;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.api.DanmakuApi;
import com.github.tvbox.osc.bean.IJKCode;
import com.github.tvbox.osc.bean.ParseBean;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.util.DanmuHelper;
import com.github.tvbox.osc.util.DefaultConfig;
import com.github.tvbox.osc.util.FileUtils;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.util.ImgUtil;
import com.github.tvbox.osc.util.OkGoHelper;
import com.github.tvbox.osc.util.PlayerHelper;
import com.github.tvbox.osc.util.SubtitleHelper;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.luoqi.mobile.R;
import com.luoqi.mobile.ui.MobileLocalFileActivity;
import com.luoqi.mobile.ui.MobileMainActivity;
import com.luoqi.mobile.util.MobileBackupHelper;
import com.luoqi.mobile.util.MobileConfig;
import com.luoqi.mobile.util.MobileLiveApiHistory;
import com.luoqi.mobile.util.MobilePrefs;
import com.luoqi.mobile.util.MobileResetHelper;
import com.luoqi.mobile.util.MobileSettingRow;
import com.luoqi.mobile.util.MobileTheme;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import tv.danmaku.ijk.media.player.IjkMediaPlayer;

/**
 * 手机端设置页：对齐 TV 端全部设置能力，采用「大标题 + 状态摘要 + 模块卡片」一级页与
 * 「导航栏 + inset-grouped 分组卡片」二级页；支持设置项搜索与分组恢复默认。
 * 所有设置行由代码生成到 settings_container。
 */
public class MobileSettingsFragment extends Fragment {
    private static final int REQUEST_LOCAL_CONFIG = 1001;

    private static final int VIEW_MODULES = 0;
    private static final int VIEW_DETAIL = 1;
    private static final int VIEW_SEARCH = 2;
    private static final String STATE_VIEW = "mobile_settings_view";
    private static final String STATE_MODULE = "mobile_settings_module";
    private static final String STATE_QUERY = "mobile_settings_query";

    private static final int ANIM_NONE = 0;
    private static final int ANIM_RIGHT = 1;
    private static final int ANIM_LEFT = 2;
    private static final int ANIM_FADE = 3;

    // 与 TV 端设置页分组保持一致：数据源与线路 / 播放与画质 / 字幕与弹幕 / 通用设置
    private static final int MODULE_DATA = 1;
    private static final int MODULE_PLAYER = 2;
    private static final int MODULE_DANMU = 3;
    private static final int MODULE_GENERAL = 4;

    private ScrollView scrollView;
    private LinearLayout container;
    /** 当前正在写入的分组卡片；addRow 会把行追加到该卡片并自动补分隔线/圆角。 */
    private LinearLayout currentCard;

    private boolean selectLocalLive;
    private int settingsView = VIEW_MODULES;
    private int currentModule = MODULE_DATA;
    private int pendingAnim = ANIM_NONE;
    private String searchQuery = "";
    private String pendingScrollTitle;
    private EditText searchInput;
    private LinearLayout searchResults;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mobile_settings, parent, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        scrollView = view.findViewById(R.id.settings_scroll);
        container = view.findViewById(R.id.settings_container);
        if (savedInstanceState != null) {
            settingsView = savedInstanceState.getInt(STATE_VIEW, VIEW_MODULES);
            currentModule = savedInstanceState.getInt(STATE_MODULE, MODULE_DATA);
            searchQuery = savedInstanceState.getString(STATE_QUERY, "");
        }
        view.setFocusableInTouchMode(true);
        view.requestFocus();
        view.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP
                        && (settingsView == VIEW_DETAIL || settingsView == VIEW_SEARCH)) {
                    handleBackPressed();
                    return true;
                }
                return false;
            }
        });
        if (scrollView != null) {
            // 二级页/搜索页支持从左边缘右滑返回（不拦截纵向滚动）
            scrollView.setOnTouchListener(new View.OnTouchListener() {
                private final float[] down = new float[2];

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            down[0] = event.getX();
                            down[1] = event.getY();
                            break;
                        case MotionEvent.ACTION_UP:
                            if (settingsView == VIEW_DETAIL || settingsView == VIEW_SEARCH) {
                                float dx = event.getX() - down[0];
                                float dy = Math.abs(event.getY() - down[1]);
                                if (dx > MobileUi.dp(requireContext(), 72)
                                        && dy < MobileUi.dp(requireContext(), 60)
                                        && down[0] < MobileUi.dp(requireContext(), 48)) {
                                    handleBackPressed();
                                }
                            }
                            break;
                        default:
                            break;
                    }
                    return false;
                }
            });
        }
        buildSettings();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_VIEW, settingsView);
        outState.putInt(STATE_MODULE, currentModule);
        outState.putString(STATE_QUERY, searchQuery);
    }

    /* ---------------- 页面构建与分组卡片 ---------------- */

    private void buildSettings() {
        if (container == null || !isAdded()) return;
        container.removeAllViews();
        currentCard = null;
        searchInput = null;
        searchResults = null;
        try {
            if (settingsView == VIEW_SEARCH) {
                buildSearchView();
            } else if (settingsView == VIEW_DETAIL) {
                buildModuleDetail(currentModule);
            } else {
                buildModuleList();
            }
        } catch (Throwable t) {
            // 兜底：任何构建异常都不能让设置页只显示半截内容或整页空白。
            try {
                container.removeAllViews();
                currentCard = null;
                addGroup("设置页加载异常");
                addRow(MobileSettingRow.row(requireContext(), "设置页加载异常",
                        String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()), null));
            } catch (Throwable ignored) {
            }
        }
        applyEnterAnimation();
        if (!TextUtils.isEmpty(pendingScrollTitle) && settingsView == VIEW_DETAIL) {
            final String title = pendingScrollTitle;
            pendingScrollTitle = null;
            scrollToSetting(title);
        }
    }

    private void applyEnterAnimation() {
        if (container == null || pendingAnim == ANIM_NONE) return;
        int animRes = pendingAnim == ANIM_RIGHT ? R.anim.setting_enter_right
                : pendingAnim == ANIM_LEFT ? R.anim.setting_enter_left : R.anim.setting_fade;
        pendingAnim = ANIM_NONE;
        try {
            container.startAnimation(AnimationUtils.loadAnimation(requireContext(), animRes));
        } catch (Throwable ignored) {
        }
    }

    /** 新增一个分组标题并开启新的分组卡片。 */
    private void addGroup(String title) {
        addGroup(title, null, null);
    }

    /** 新增一个分组标题（右侧可带「恢复默认」等操作）并开启新的分组卡片。 */
    private void addGroup(String title, String action, final Runnable onAction) {
        if (container == null || !isAdded()) return;
        currentCard = null;
        Context ctx = requireContext();
        if (TextUtils.isEmpty(action) || onAction == null) {
            container.addView(MobileSettingRow.group(ctx, title));
        } else {
            container.addView(MobileSettingRow.group(ctx, title, action, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onAction.run();
                }
            }));
        }
        currentCard = MobileSettingRow.card(ctx);
        container.addView(currentCard);
    }

    /** 把设置行加入当前分组卡片，自动插入分隔线并刷新首/末行圆角与按压背景。 */
    private void addRow(View row) {
        if (row == null || container == null || !isAdded()) return;
        Context ctx = requireContext();
        if (currentCard == null) {
            container.addView(row);
            return;
        }
        if (currentCard.getChildCount() > 0) {
            currentCard.addView(MobileSettingRow.divider(ctx));
        }
        currentCard.addView(row);
        MobileSettingRow.applyCardStyle(currentCard);
    }

    /* ---------------- 一级页：模块列表 ---------------- */

    private void buildModuleList() {
        Context ctx = requireContext();
        container.addView(rootHeader());
        container.addView(MobileSettingRow.searchEntry(ctx, "搜索设置项", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSearchView();
            }
        }));
        container.addView(statusCardView());
        container.addView(MobileSettingRow.moduleCard(ctx, R.drawable.ic_mobile_tune, "数据源与线路",
                "点播/直播接口、线路、首页与搜索", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showModule(MODULE_DATA);
                    }
                }));
        container.addView(MobileSettingRow.moduleCard(ctx, R.drawable.ic_mobile_play, "播放与画质",
                "播放器、解码、画面比例与直播偏好", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showModule(MODULE_PLAYER);
                    }
                }));
        container.addView(MobileSettingRow.moduleCard(ctx, R.drawable.ic_mobile_danmu, "字幕与弹幕",
                "弹幕、字幕、安全 DNS", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showModule(MODULE_DANMU);
                    }
                }));
        container.addView(MobileSettingRow.moduleCard(ctx, R.drawable.ic_mobile_settings, "通用设置",
                "历史、缓存、备份、重置APP", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showModule(MODULE_GENERAL);
                    }
                }));

        // 底部版本小字
        TextView footer = new TextView(ctx);
        footer.setText("洛奇TV v" + DefaultConfig.getAppVersionName(ctx));
        footer.setTextColor(ctx.getResources().getColor(R.color.setting_text_desc));
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fp.leftMargin = MobileUi.dp(ctx, 16);
        fp.rightMargin = MobileUi.dp(ctx, 16);
        fp.topMargin = MobileUi.dp(ctx, 10);
        fp.bottomMargin = MobileUi.dp(ctx, 8);
        container.addView(footer, fp);
    }

    /** 一级页大标题（左对齐 26sp）。 */
    private View rootHeader() {
        Context ctx = requireContext();
        TextView title = new TextView(ctx);
        title.setText("设置");
        title.setTextColor(ctx.getResources().getColor(R.color.setting_text_primary));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(MobileUi.dp(ctx, 16), MobileUi.dp(ctx, 14), MobileUi.dp(ctx, 16), MobileUi.dp(ctx, 12));
        return title;
    }

    /** 当前接口/首页站点/版本号摘要卡。 */
    private View statusCardView() {
        String api = hawk(HawkConfig.API_URL, "");
        String apiName = apiLineDisplayName(api);
        String homeName = homeSourceName();
        String sub = "首页站点：" + (TextUtils.isEmpty(homeName) ? "未选择" : homeName)
                + " · v" + DefaultConfig.getAppVersionName(requireContext());
        return MobileSettingRow.statusCard(requireContext(), "当前接口", apiName, sub, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showModule(MODULE_DATA);
            }
        });
    }

    private String apiLineDisplayName(String url) {
        if (TextUtils.isEmpty(url)) return "未配置接口";
        try {
            String name = HistoryHelper.getApiLineName(url);
            if (!TextUtils.isEmpty(name) && !name.equals(url)) return name;
        } catch (Throwable ignored) {
        }
        String s = url;
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        int slash = s.indexOf('/');
        if (slash > 0) s = s.substring(0, slash);
        return s;
    }

    private void showModule(int module) {
        currentModule = module;
        settingsView = VIEW_DETAIL;
        pendingAnim = ANIM_RIGHT;
        buildSettings();
        scrollToTop();
    }

    private void backToModules() {
        hideKeyboard();
        settingsView = VIEW_MODULES;
        pendingAnim = ANIM_LEFT;
        buildSettings();
        scrollToTop();
    }

    /**
     * 供宿主 Activity 处理系统返回键：二级设置页/设置搜索页返回一级设置页，
     * 一级设置页不拦截（交由 MainActivity 切回首页或退出）。
     */
    public boolean handleBackPressed() {
        if (settingsView == VIEW_DETAIL || settingsView == VIEW_SEARCH) {
            backToModules();
            return true;
        }
        return false;
    }

    private void scrollToTop() {
        if (scrollView != null) {
            try {
                scrollView.scrollTo(0, 0);
            } catch (Throwable ignored) {
            }
        }
    }

    private String moduleTitle(int module) {
        switch (module) {
            case MODULE_PLAYER:
                return "播放与画质";
            case MODULE_DANMU:
                return "字幕与弹幕";
            case MODULE_GENERAL:
                return "通用设置";
            case MODULE_DATA:
            default:
                return "数据源与线路";
        }
    }

    private void buildModuleDetail(int module) {
        container.addView(MobileSettingRow.header(requireContext(), moduleTitle(module),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        backToModules();
                    }
                }));

        switch (module) {
            case MODULE_PLAYER:
                safeBuild(new Runnable() {
                    @Override
                    public void run() {
                        buildPlayerGroup();
                    }
                });
                safeBuild(new Runnable() {
                    @Override
                    public void run() {
                        buildLivePreferenceGroup();
                    }
                });
                break;
            case MODULE_DANMU:
                safeBuild(new Runnable() {
                    @Override
                    public void run() {
                        buildDanmuGroup();
                    }
                });
                safeBuild(new Runnable() {
                    @Override
                    public void run() {
                        buildSubtitleGroup();
                    }
                });
                break;
            case MODULE_GENERAL:
                safeBuild(new Runnable() {
                    @Override
                    public void run() {
                        buildGeneralGroup();
                    }
                });
                break;
            case MODULE_DATA:
            default:
                safeBuild(new Runnable() {
                    @Override
                    public void run() {
                        buildNetworkGroup();
                    }
                });
                safeBuild(new Runnable() {
                    @Override
                    public void run() {
                        buildLiveGroup();
                    }
                });
                safeBuild(new Runnable() {
                    @Override
                    public void run() {
                        buildHomeGroup();
                    }
                });
                safeBuild(new Runnable() {
                    @Override
                    public void run() {
                        buildHistorySearchGroup();
                    }
                });
                break;
        }
    }

    /**
     * 单组设置失败不能拖垮整个设置页：记录异常并继续渲染其他分组。
     */
    private void safeBuild(Runnable builder) {
        try {
            builder.run();
        } catch (Throwable t) {
            try {
                addGroup("部分设置加载失败");
                addRow(MobileSettingRow.row(requireContext(), "部分设置加载失败",
                        String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()), null));
            } catch (Throwable ignored) {
            }
        }
    }

    /* ---------------- 设置项搜索 ---------------- */

    private static final class SettingEntry {
        final int module;
        final String title;
        final String keywords;

        SettingEntry(int module, String title, String keywords) {
            this.module = module;
            this.title = title;
            this.keywords = keywords;
        }

        boolean matches(String query) {
            if (query == null || query.isEmpty()) return true;
            if (title != null && title.toLowerCase(Locale.ROOT).contains(query)) return true;
            return keywords != null && keywords.toLowerCase(Locale.ROOT).contains(query);
        }
    }

    private void openSearchView() {
        settingsView = VIEW_SEARCH;
        searchQuery = "";
        pendingAnim = ANIM_FADE;
        buildSettings();
        scrollToTop();
    }

    private void buildSearchView() {
        final Context ctx = requireContext();
        container.addView(MobileSettingRow.header(ctx, "搜索设置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                backToModules();
            }
        }));

        searchInput = new EditText(ctx);
        searchInput.setSingleLine(true);
        searchInput.setHint("输入关键词搜索设置项");
        searchInput.setText(searchQuery == null ? "" : searchQuery);
        searchInput.setSelection(searchInput.getText() == null ? 0 : searchInput.getText().length());
        searchInput.setTextColor(ctx.getResources().getColor(R.color.setting_text_primary));
        searchInput.setHintTextColor(ctx.getResources().getColor(R.color.setting_text_hint));
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        searchInput.setBackgroundResource(R.drawable.setting_bg_input);
        searchInput.setPadding(MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 12));
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ip.leftMargin = MobileUi.dp(ctx, 16);
        ip.rightMargin = MobileUi.dp(ctx, 16);
        ip.topMargin = MobileUi.dp(ctx, 12);
        ip.bottomMargin = MobileUi.dp(ctx, 4);
        container.addView(searchInput, ip);

        searchResults = new LinearLayout(ctx);
        searchResults.setOrientation(LinearLayout.VERTICAL);
        container.addView(searchResults, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                searchQuery = s == null ? "" : s.toString().trim();
                renderSearchResults();
            }
        });
        renderSearchResults();
        searchInput.requestFocus();
        searchInput.post(new Runnable() {
            @Override
            public void run() {
                try {
                    InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null && searchInput != null) {
                        imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private void renderSearchResults() {
        if (searchResults == null || !isAdded()) return;
        final Context ctx = requireContext();
        searchResults.removeAllViews();
        String query = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        List<SettingEntry> matches = new ArrayList<>();
        for (SettingEntry entry : settingIndex()) {
            if (entry.matches(query)) matches.add(entry);
        }
        if (matches.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText("未找到匹配的设置项");
            empty.setTextColor(ctx.getResources().getColor(R.color.setting_text_secondary));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, MobileUi.dp(ctx, 40), 0, MobileUi.dp(ctx, 40));
            searchResults.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return;
        }
        LinearLayout card = MobileSettingRow.card(ctx);
        searchResults.addView(card);
        boolean first = true;
        for (final SettingEntry entry : matches) {
            if (!first) card.addView(MobileSettingRow.divider(ctx));
            first = false;
            View row = MobileSettingRow.row(ctx, entry.title, moduleTitle(entry.module), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hideKeyboard();
                    pendingScrollTitle = entry.title;
                    showModule(entry.module);
                }
            });
            card.addView(row);
        }
        MobileSettingRow.applyCardStyle(card);
    }

    private List<SettingEntry> settingIndex() {
        List<SettingEntry> list = new ArrayList<>();
        // 数据源与线路
        addIndex(list, MODULE_DATA, "点播接口地址", "接口 api 地址 url");
        addIndex(list, MODULE_DATA, "接口历史 / 线路", "线路 历史 切换 删除");
        addIndex(list, MODULE_DATA, "首页站点切换", "站点 首页");
        addIndex(list, MODULE_DATA, "本地配置文件", "本地 配置 文件");
        addIndex(list, MODULE_DATA, "默认解析", "解析 parse");
        addIndex(list, MODULE_DATA, "安全 DNS (DoH)", "dns doh 安全 网络");
        addIndex(list, MODULE_DATA, "直播接口地址", "直播 接口 地址");
        addIndex(list, MODULE_DATA, "EPG 节目单地址", "epg 节目单");
        addIndex(list, MODULE_DATA, "直播本地配置文件", "直播 本地 配置");
        addIndex(list, MODULE_DATA, "直播默认播放器", "直播 播放器");
        addIndex(list, MODULE_DATA, "首页推荐数据", "首页 推荐 豆瓣");
        addIndex(list, MODULE_DATA, "首页推荐多行显示", "首页 推荐 多行");
        addIndex(list, MODULE_DATA, "播放失败自动换线", "自动 换线 播放失败");
        addIndex(list, MODULE_DATA, "历史记录保留数量", "历史 数量");
        addIndex(list, MODULE_DATA, "历史记录合并", "历史 合并");
        addIndex(list, MODULE_DATA, "搜索结果展示", "搜索 展示 列表 缩略图");
        addIndex(list, MODULE_DATA, "模糊搜索模式", "模糊 精确 搜索");
        addIndex(list, MODULE_DATA, "搜索并发线程", "搜索 线程 并发 速度");
        addIndex(list, MODULE_DATA, "搜索源管理", "搜索 源 管理");
        addIndex(list, MODULE_DATA, "清空搜索历史", "清空 搜索 历史");
        // 播放与画质
        addIndex(list, MODULE_PLAYER, "点播默认播放器", "播放器 点播");
        addIndex(list, MODULE_PLAYER, "渲染方式", "渲染 textureview surfaceview");
        addIndex(list, MODULE_PLAYER, "点播画面比例", "比例 画面");
        addIndex(list, MODULE_PLAYER, "直播画面比例", "比例 直播 画面");
        addIndex(list, MODULE_PLAYER, "IJK 解码方式", "解码 ijk");
        addIndex(list, MODULE_PLAYER, "IJK 边播边缓存", "缓存 边播 边下");
        addIndex(list, MODULE_PLAYER, "显示当前时间", "直播 时间");
        addIndex(list, MODULE_PLAYER, "显示网速", "直播 网速");
        addIndex(list, MODULE_PLAYER, "显示分辨率", "直播 分辨率");
        addIndex(list, MODULE_PLAYER, "直播超时换源", "直播 超时 换源");
        // 字幕与弹幕
        addIndex(list, MODULE_DANMU, "弹幕总开关", "弹幕 开关");
        addIndex(list, MODULE_DANMU, "弹幕接口", "弹幕 接口 api");
        addIndex(list, MODULE_DANMU, "弹幕显示行数", "弹幕 行数");
        addIndex(list, MODULE_DANMU, "弹幕滚动速度", "弹幕 速度");
        addIndex(list, MODULE_DANMU, "弹幕透明度", "弹幕 透明");
        addIndex(list, MODULE_DANMU, "弹幕字号比例", "弹幕 字号");
        addIndex(list, MODULE_DANMU, "弹幕随机颜色", "弹幕 颜色");
        addIndex(list, MODULE_DANMU, "字幕字号", "字幕 字号");
        addIndex(list, MODULE_DANMU, "字幕时间延迟(ms)", "字幕 延迟 时间");
        // 通用设置
        addIndex(list, MODULE_GENERAL, "配色风格", "主题 深色 浅色 外观");
        addIndex(list, MODULE_GENERAL, "数据备份与恢复", "备份 恢复");
        addIndex(list, MODULE_GENERAL, "清理图片缓存", "缓存 图片 清理");
        addIndex(list, MODULE_GENERAL, "清理播放缓存", "缓存 播放 清理");
        addIndex(list, MODULE_GENERAL, "重置APP", "重置 恢复出厂 清空");
        addIndex(list, MODULE_GENERAL, "关于", "关于 声明");
        addIndex(list, MODULE_GENERAL, "当前版本", "版本 version");
        return list;
    }

    private void addIndex(List<SettingEntry> list, int module, String title, String keywords) {
        list.add(new SettingEntry(module, title, keywords));
    }

    private void scrollToSetting(final String title) {
        if (container == null || scrollView == null) return;
        scrollView.post(new Runnable() {
            @Override
            public void run() {
                try {
                    View target = findRowByTitle(container, title);
                    if (target == null) return;
                    int[] containerLoc = new int[2];
                    int[] targetLoc = new int[2];
                    container.getLocationOnScreen(containerLoc);
                    target.getLocationOnScreen(targetLoc);
                    int offset = MobileUi.dp(requireContext(), 72);
                    int y = (targetLoc[1] - containerLoc[1]) - offset;
                    scrollView.smoothScrollTo(0, Math.max(0, y));
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private View findRowByTitle(View view, String title) {
        if (view == null) return null;
        Object tag = view.getTag(R.id.mobile_row_title);
        if (tag instanceof String && TextUtils.equals((String) tag, title)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findRowByTitle(group.getChildAt(i), title);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && searchInput != null) {
                imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Hawk 读取兜底：老版本遗留配置/接口解析写入类型不一致时（例如 LIVE_PLAY_TYPE 被存成 String），
     * 按默认值类型做安全转换，避免调用处强转抛 ClassCastException 导致设置项加载失败。
     */
    @SuppressWarnings("unchecked")
    private <T> T hawk(String key, T def) {
        try {
            Object value = Hawk.get(key, def);
            if (value == null) return def;
            if (def instanceof Integer) {
                return (T) Integer.valueOf(MobilePrefs.getInt(key, (Integer) def));
            }
            if (def instanceof Long) {
                return (T) Long.valueOf(MobilePrefs.getLong(key, (Long) def));
            }
            if (def instanceof Float) {
                return (T) Float.valueOf(MobilePrefs.getFloat(key, (Float) def));
            }
            if (def instanceof Boolean) {
                return (T) Boolean.valueOf(MobilePrefs.getBool(key, (Boolean) def));
            }
            if (def instanceof String) {
                return (T) String.valueOf(value);
            }
            return (T) value;
        } catch (Throwable t) {
            return def;
        }
    }

    /**
     * 切换接口 / 线路 / 首页数据源后：通知首页重新加载，并自动切回首页 Tab，
     * 避免用户停留在设置页手动返回后看到旧数据或空页面。
     */
    private void backToHomeAndRefresh(int eventType, Object obj) {
        EventBus.getDefault().post(new RefreshEvent(eventType, obj));
        if (getActivity() instanceof MobileMainActivity) {
            ((MobileMainActivity) getActivity()).selectHomeTab();
        }
    }

    /** 弹幕滚动速度档位：数值为 DanmakuContext 的 scrollSpeedFactor，数值越大滚动越慢。 */
    private static final float[] DANMU_SPEED_VALUES = {4.0f, 3.0f, 2.4f, 1.8f, 1.5f, 1.0f, 0.6f};
    private static final String[] DANMU_SPEED_LABELS = {"极慢", "很慢", "较慢", "慢", "适中", "快", "很快"};

    private String danmuSpeedName(float speed) {
        return DANMU_SPEED_LABELS[nearestDanmuSpeed(speed)];
    }

    private int nearestDanmuSpeed(float speed) {
        int best = 0;
        float diff = Float.MAX_VALUE;
        for (int i = 0; i < DANMU_SPEED_VALUES.length; i++) {
            float d = Math.abs(DANMU_SPEED_VALUES[i] - speed);
            if (d < diff) {
                diff = d;
                best = i;
            }
        }
        return best;
    }

    /* ---------------- 分组恢复默认 ---------------- */

    private void resetGroupDefaults(final String group) {
        MobileUi.confirm(requireContext(), "恢复默认", "确定将「" + group + "」下的设置恢复为默认值吗？", "恢复默认", new Runnable() {
            @Override
            public void run() {
                applyGroupDefaults(group);
                buildSettings();
                MobileUi.toast(getContext(), "已恢复默认设置");
            }
        });
    }

    private void applyGroupDefaults(String group) {
        if ("播放器".equals(group)) {
            Hawk.put(HawkConfig.PLAY_TYPE, 2);
            Hawk.put(HawkConfig.PLAY_RENDER, 0);
            Hawk.put(HawkConfig.PLAY_SCALE, 0);
            Hawk.put(HawkConfig.LIVE_PLAY_SCALE, 0);
            Hawk.put(HawkConfig.IJK_CODEC, "硬解码");
            Hawk.put(HawkConfig.IJK_CACHE_PLAY, false);
            try {
                PlayerHelper.init();
            } catch (Throwable ignored) {
            }
        } else if ("直播偏好".equals(group)) {
            Hawk.put(HawkConfig.LIVE_SHOW_TIME, false);
            Hawk.put(HawkConfig.LIVE_SHOW_NET_SPEED, false);
            Hawk.put(HawkConfig.LIVE_SHOW_RESOLUTION, false);
            Hawk.put(HawkConfig.LIVE_CONNECT_TIMEOUT, 1);
        } else if ("首页与推荐".equals(group)) {
            Hawk.put(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC);
            Hawk.put(HawkConfig.HOME_REC_STYLE, HawkConfig.DEFAULT_HOME_REC_STYLE);
            Hawk.put(HawkConfig.AUTO_SWITCH_LINE, true);
            EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_REFRESH));
        } else if ("弹幕".equals(group)) {
            DanmuHelper.setOpen(true);
            DanmuHelper.setMaxLine(3);
            DanmuHelper.setSpeed(1.5f);
            DanmuHelper.setAlpha(0.9f);
            DanmuHelper.setSizeScale(0.8f);
            DanmuHelper.setRandomColor(false);
            EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, true));
        }
    }

    /* ---------------- 接口与网络 ---------------- */

    private void buildNetworkGroup() {
        addGroup("接口与网络");

        final View[] apiUrlRef = new View[1];
        apiUrlRef[0] = MobileSettingRow.row(requireContext(), "点播接口地址", hawk(HawkConfig.API_URL, ""), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.input(requireContext(), "点播接口地址", "输入 API 地址", hawk(HawkConfig.API_URL, ""), false, new MobileUi.OnText() {
                    @Override
                    public void onText(String text) {
                        if (TextUtils.isEmpty(text)) {
                            MobileUi.toast(getContext(), "接口地址不能为空");
                            return;
                        }
                        String old = hawk(HawkConfig.API_URL, "");
                        Hawk.put(HawkConfig.API_URL, text);
                        HistoryHelper.setApiHistory(text);
                        SourceViewModel.clearRuntimeCache();
                        MobileConfig.reset();
                        MobileSettingRow.setValue(apiUrlRef[0], text);
                        MobileUi.toast(getContext(), old.equals(text) ? "接口地址已更新" : "接口已切换，正在重新加载");
                        backToHomeAndRefresh(RefreshEvent.TYPE_API_URL_CHANGE, text);
                    }
                });
            }
        });
        addRow(apiUrlRef[0]);

        addRow(MobileSettingRow.row(requireContext(), "接口历史 / 线路", "选择/管理历史地址", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showApiHistory();
            }
        }));

        addRow(MobileSettingRow.row(requireContext(), "首页站点切换", homeSourceName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseHomeSource();
            }
        }));

        addRow(MobileSettingRow.row(requireContext(), "本地配置文件", "从 TVBox 目录选择", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseLocalConfig(false);
            }
        }));

        addRow(MobileSettingRow.row(requireContext(), "默认解析", defaultParseName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseDefaultParse();
            }
        }));

        final View[] dnsRef = new View[1];
        dnsRef[0] = MobileSettingRow.row(requireContext(), "安全 DNS (DoH)", dnsName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final List<String> list = OkGoHelper.dnsHttpsList;
                MobileUi.singleChoice(requireContext(), "安全 DNS", list, hawk(HawkConfig.DOH_URL, 0), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.DOH_URL, which);
                        OkGoHelper.reloadDns();
                        IjkMediaPlayer.toggleDotPort(which > 0);
                        if (which < list.size()) MobileSettingRow.setValue(dnsRef[0], list.get(which));
                        MobileUi.toast(getContext(), "安全 DNS 已切换");
                    }
                });
            }
        });
        addRow(dnsRef[0]);
    }

    /**
     * 接口历史 / 线路：一行一个，默认高亮当前生效线路；
     * 点击整行即加载该线路配置并回到主页，点击右侧删除图标即删除该接口。
     * 删除当前生效项自动切到第一条并加载回主页；删空则清空全部配置并回到无配置状态。
     */
    private void showApiHistory() {
        final ArrayList<String> history = hawk(HawkConfig.API_HISTORY, new ArrayList<String>());
        if (history == null || history.isEmpty()) {
            MobileUi.toast(getContext(), "暂无历史接口地址");
            return;
        }
        String current = hawk(HawkConfig.API_URL, "");
        int checked = 0;
        final List<String> display = new ArrayList<>();
        for (int i = 0; i < history.size(); i++) {
            String entry = history.get(i);
            String name = HistoryHelper.getApiLineName(entry);
            String url = HistoryHelper.getApiLineUrl(entry);
            if (current.equals(url)) checked = i;
            display.add(TextUtils.isEmpty(name) || name.equals(url) ? url : name + " | " + url);
        }
        MobileUi.singleChoiceWithDelete(requireContext(), "接口历史 / 线路", display, checked,
                new MobileUi.OnSelectDelete() {
                    @Override
                    public void onSelect(int which) {
                        if (which < 0 || which >= history.size()) return;
                        applyApiLine(history.get(which));
                    }

                    @Override
                    public boolean onDelete(int which) {
                        if (which < 0 || which >= history.size()) return false;
                        String entry = history.get(which);
                        boolean close = deleteApiLine(entry);
                        if (!close) history.remove(which);
                        return close;
                    }
                });
    }

    /** 点击某条接口历史：对齐 TV 端点击即生效，加载该线路并回到主页刷新。 */
    private void applyApiLine(String entry) {
        String url = HistoryHelper.getApiLineUrl(entry);
        if (TextUtils.isEmpty(url)) return;
        HistoryHelper.clearApiLineList();
        String current = hawk(HawkConfig.API_URL, "");
        if (!current.equals(url)) {
            Hawk.put(HawkConfig.API_URL, url);
            Hawk.put(HawkConfig.LIVE_API_URL, url);
            HistoryHelper.setLiveApiHistory(url);
            HistoryHelper.setApiLineHistory(entry);
        }
        SourceViewModel.clearRuntimeCache();
        MobileConfig.reset();
        buildSettings();
        MobileUi.toast(getContext(), current.equals(url) ? "已重新加载当前线路" : "接口已切换，正在重新加载");
        backToHomeAndRefresh(RefreshEvent.TYPE_API_URL_CHANGE, url);
    }

    /** 删除某条接口历史，返回 true 关闭弹窗（切换/删空需加载回主页），false 保留并刷新列表。 */
    private boolean deleteApiLine(String entry) {
        String url = HistoryHelper.getApiLineUrl(entry);
        String current = hawk(HawkConfig.API_URL, "");
        boolean isCurrent = url.equals(current);
        HistoryHelper.removeApiHistoryByUrl(url);

        ArrayList<String> history = hawk(HawkConfig.API_HISTORY, new ArrayList<String>());
        if (history == null || history.isEmpty()) {
            Hawk.put(HawkConfig.API_URL, "");
            Hawk.put(HawkConfig.LIVE_API_URL, "");
            HistoryHelper.clearApiLineList();
            ApiConfig.get().clearConfigForEmptyHistory();
            SourceViewModel.clearRuntimeCache();
            MobileConfig.reset();
            buildSettings();
            MobileUi.toast(getContext(), "已删除全部线路，请在配置地址中添加");
            backToHomeAndRefresh(RefreshEvent.TYPE_API_URL_CHANGE, "");
            return true;
        }

        if (isCurrent) {
            String nextEntry = history.get(0);
            String nextUrl = HistoryHelper.getApiLineUrl(nextEntry);
            HistoryHelper.clearApiLineList();
            Hawk.put(HawkConfig.API_URL, nextUrl);
            Hawk.put(HawkConfig.LIVE_API_URL, nextUrl);
            HistoryHelper.setLiveApiHistory(nextUrl);
            SourceViewModel.clearRuntimeCache();
            MobileConfig.reset();
            buildSettings();
            MobileUi.toast(getContext(), "已切换至第一条线路，正在重新加载");
            backToHomeAndRefresh(RefreshEvent.TYPE_API_URL_CHANGE, nextUrl);
            return true;
        }
        MobileUi.toast(getContext(), "已删除该线路");
        return false;
    }

    private void chooseHomeSource() {
        final List<SourceBean> sites = ApiConfig.get().getSwitchSourceBeanList();
        if (sites.isEmpty()) {
            MobileUi.toast(getContext(), "暂无可切换的站点");
            return;
        }
        List<String> names = new ArrayList<>();
        int checked = 0;
        SourceBean current = ApiConfig.get().getHomeSourceBean();
        for (int i = 0; i < sites.size(); i++) {
            SourceBean bean = sites.get(i);
            names.add(bean.getName() == null ? bean.getKey() : bean.getName());
            if (current != null && current.getKey() != null && current.getKey().equals(bean.getKey())) checked = i;
        }
        MobileUi.singleChoice(requireContext(), "首页站点切换", names, checked, 2, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                ApiConfig.get().setSourceBean(sites.get(which));
                SourceViewModel.clearRuntimeCache();
                buildSettings();
                MobileUi.toast(getContext(), "首页站点已切换");
                backToHomeAndRefresh(RefreshEvent.TYPE_HOME_SOURCE_CHANGE, "");
            }
        });
    }

    private String homeSourceName() {
        try {
            SourceBean bean = ApiConfig.get().getHomeSourceBean();
            return bean == null || bean.getName() == null ? "" : bean.getName();
        } catch (Throwable t) {
            return "";
        }
    }

    private void chooseDefaultParse() {
        final List<ParseBean> parses = ApiConfig.get().getParseBeanList();
        List<String> names = new ArrayList<>();
        names.add("不使用（自动嗅探）");
        int checked = 0;
        String current = MobilePrefs.getString(HawkConfig.DEFAULT_PARSE, "");
        if (parses != null) {
            for (int i = 0; i < parses.size(); i++) {
                ParseBean bean = parses.get(i);
                names.add(TextUtils.isEmpty(bean.getName()) ? "解析 " + (i + 1) : bean.getName());
                if (!TextUtils.isEmpty(current) && current.equals(bean.getName())) checked = i + 1;
            }
        }
        MobileUi.singleChoice(requireContext(), "默认解析", names, checked, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which == 0) {
                    // 不使用默认解析：清空持久化值，避免 setDefaultParse(null) 触发空指针
                    Hawk.put(HawkConfig.DEFAULT_PARSE, "");
                } else {
                    ApiConfig.get().setDefaultParse(parses.get(which - 1));
                }
                buildSettings();
                MobileUi.toast(getContext(), "默认解析已设置");
            }
        });
    }

    private String defaultParseName() {
        try {
            ParseBean bean = com.luoqi.mobile.util.MobileParseHelper.getDefaultParseBean();
            return bean == null || TextUtils.isEmpty(bean.getName()) ? "自动嗅探" : bean.getName();
        } catch (Throwable t) {
            return "自动嗅探";
        }
    }

    private String dnsName() {
        try {
            int index = hawk(HawkConfig.DOH_URL, 0);
            List<String> list = OkGoHelper.dnsHttpsList;
            return index >= 0 && index < list.size() ? list.get(index) : "关闭";
        } catch (Throwable t) {
            return "关闭";
        }
    }

    private void chooseLocalConfig(final boolean live) {
        selectLocalLive = live;
        try {
            Intent intent = new Intent(requireContext(), MobileLocalFileActivity.class);
            intent.putExtra(MobileLocalFileActivity.EXTRA_LIVE, live);
            startActivityForResult(intent, REQUEST_LOCAL_CONFIG);
        } catch (Throwable t) {
            MobileUi.toast(getContext(), "无法打开文件选择器");
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_LOCAL_CONFIG || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        String api = localConfigToApi(data.getData());
        if (TextUtils.isEmpty(api)) {
            MobileUi.toast(getContext(), "读取本地配置失败");
            return;
        }
        if (selectLocalLive) {
            Hawk.put(HawkConfig.LIVE_API_URL, api);
            HistoryHelper.setLiveApiHistory(api);
            EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_LIVE_API_URL_CHANGE, api));
        } else {
            Hawk.put(HawkConfig.API_URL, api);
            HistoryHelper.setApiHistory(api);
            SourceViewModel.clearRuntimeCache();
            MobileConfig.reset();
            backToHomeAndRefresh(RefreshEvent.TYPE_API_URL_CHANGE, api);
        }
        buildSettings();
        MobileUi.toast(getContext(), "本地配置已应用，即将重新加载");
    }

    private String localConfigToApi(Uri uri) {
        try {
            String path = "file".equalsIgnoreCase(uri.getScheme()) ? uri.getPath() : null;
            String root = FileUtils.getExternalCachePath() + "/config";
            if (TextUtils.isEmpty(path)) {
                File dir = new File(root);
                if (!dir.exists()) dir.mkdirs();
                String name = TextUtils.isEmpty(uri.getLastPathSegment()) ? "local_config.json" : uri.getLastPathSegment();
                File target = new File(dir, name);
                java.io.InputStream in = requireContext().getContentResolver().openInputStream(uri);
                if (in == null) return "";
                java.io.FileOutputStream out = new java.io.FileOutputStream(target);
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) != -1) out.write(buf, 0, len);
                out.close();
                in.close();
                path = target.getAbsolutePath();
            }
            String storageRoot = android.os.Environment.getExternalStorageDirectory().getAbsolutePath();
            if (path.startsWith(storageRoot)) {
                return "clan://localhost/" + path.substring(storageRoot.length()).replaceFirst("^/+", "");
            }
            if (path.startsWith(root)) {
                return "clan://localhost/" + path.substring(android.os.Environment.getExternalStorageDirectory().getAbsolutePath().length()).replaceFirst("^/+", "");
            }
            return "";
        } catch (Throwable t) {
            return "";
        }
    }

    /* ---------------- 直播接口 ---------------- */

    private void buildLiveGroup() {
        addGroup("直播");

        final View[] liveUrlRef = new View[1];
        liveUrlRef[0] = MobileSettingRow.row(requireContext(), "直播接口地址", hawk(HawkConfig.LIVE_API_URL, ""), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.input(requireContext(), "直播接口地址", "输入直播源地址", hawk(HawkConfig.LIVE_API_URL, ""), false, new MobileUi.OnText() {
                    @Override
                    public void onText(String text) {
                        Hawk.put(HawkConfig.LIVE_API_URL, text);
                        if (!TextUtils.isEmpty(text)) HistoryHelper.setLiveApiHistory(text);
                        EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_LIVE_API_URL_CHANGE, text));
                        MobileSettingRow.setValue(liveUrlRef[0], text);
                        MobileUi.toast(getContext(), "直播地址已保存");
                    }
                });
            }
        });
        addRow(liveUrlRef[0]);

        addRow(MobileSettingRow.row(requireContext(), "直播地址历史", "选择/管理历史地址", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileLiveApiHistory.show(requireContext(), new Runnable() {
                    @Override
                    public void run() {
                        MobileSettingRow.setValue(liveUrlRef[0], hawk(HawkConfig.LIVE_API_URL, ""));
                    }
                });
            }
        }));

        final View[] epgUrlRef = new View[1];
        epgUrlRef[0] = MobileSettingRow.row(requireContext(), "EPG 节目单地址", hawk(HawkConfig.EPG_URL, ""), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.input(requireContext(), "EPG 节目单地址", "输入 EPG 地址", hawk(HawkConfig.EPG_URL, ""), false, new MobileUi.OnText() {
                    @Override
                    public void onText(String text) {
                        Hawk.put(HawkConfig.EPG_URL, text);
                        EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_EPG_URL_CHANGE, text));
                        MobileSettingRow.setValue(epgUrlRef[0], text);
                        MobileUi.toast(getContext(), "EPG 地址已保存");
                    }
                });
            }
        });
        addRow(epgUrlRef[0]);

        addRow(MobileSettingRow.row(requireContext(), "直播本地配置文件", "从 TVBox 目录选择", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseLocalConfig(true);
            }
        }));

        final View[] livePlayerRef = new View[1];
        livePlayerRef[0] = MobileSettingRow.row(requireContext(), "直播默认播放器", PlayerHelper.getPlayerName(hawk(HawkConfig.LIVE_PLAY_TYPE, 2)), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choosePlayer(HawkConfig.LIVE_PLAY_TYPE, livePlayerRef[0]);
            }
        });
        addRow(livePlayerRef[0]);
    }

    /* ---------------- 播放器 ---------------- */

    private void buildPlayerGroup() {
        addGroup("播放器", "恢复默认", new Runnable() {
            @Override
            public void run() {
                resetGroupDefaults("播放器");
            }
        });

        final View[] playerRef = new View[1];
        playerRef[0] = MobileSettingRow.row(requireContext(), "点播默认播放器", PlayerHelper.getPlayerName(hawk(HawkConfig.PLAY_TYPE, 2)), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choosePlayer(HawkConfig.PLAY_TYPE, playerRef[0]);
            }
        });
        addRow(playerRef[0]);

        final View[] renderRef = new View[1];
        renderRef[0] = MobileSettingRow.row(requireContext(), "渲染方式", PlayerHelper.getRenderName(hawk(HawkConfig.PLAY_RENDER, 0)), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                items.add("TextureView");
                items.add("SurfaceView");
                MobileUi.singleChoice(requireContext(), "渲染方式", items, hawk(HawkConfig.PLAY_RENDER, 0), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.PLAY_RENDER, which);
                        PlayerHelper.init();
                        MobileSettingRow.setValue(renderRef[0], PlayerHelper.getRenderName(which));
                    }
                });
            }
        });
        addRow(renderRef[0]);

        final View[] scaleRef = new View[1];
        scaleRef[0] = MobileSettingRow.row(requireContext(), "点播画面比例", PlayerHelper.getScaleName(hawk(HawkConfig.PLAY_SCALE, 0)), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = scaleNames();
                MobileUi.singleChoice(requireContext(), "点播画面比例", items, hawk(HawkConfig.PLAY_SCALE, 0), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.PLAY_SCALE, which);
                        MobileSettingRow.setValue(scaleRef[0], PlayerHelper.getScaleName(which));
                    }
                });
            }
        });
        addRow(scaleRef[0]);

        final View[] liveScaleRef = new View[1];
        liveScaleRef[0] = MobileSettingRow.row(requireContext(), "直播画面比例", PlayerHelper.getScaleName(hawk(HawkConfig.LIVE_PLAY_SCALE, 0)), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = scaleNames();
                MobileUi.singleChoice(requireContext(), "直播画面比例", items, hawk(HawkConfig.LIVE_PLAY_SCALE, 0), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.LIVE_PLAY_SCALE, which);
                        MobileSettingRow.setValue(liveScaleRef[0], PlayerHelper.getScaleName(which));
                    }
                });
            }
        });
        addRow(liveScaleRef[0]);

        final View[] codecRef = new View[1];
        codecRef[0] = MobileSettingRow.row(requireContext(), "IJK 解码方式", hawk(HawkConfig.IJK_CODEC, "硬解码"), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final List<IJKCode> codes = ApiConfig.get().getIjkCodes();
                if (codes == null || codes.isEmpty()) {
                    MobileUi.toast(getContext(), "暂无可选解码方式");
                    return;
                }
                List<String> names = new ArrayList<>();
                int checked = 0;
                String sel = hawk(HawkConfig.IJK_CODEC, "硬解码");
                for (int i = 0; i < codes.size(); i++) {
                    names.add(codes.get(i).getName());
                    if (codes.get(i).getName().equals(sel)) checked = i;
                }
                MobileUi.singleChoice(requireContext(), "IJK 解码方式", names, checked, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        codes.get(which).selected(true);
                        MobileSettingRow.setValue(codecRef[0], codes.get(which).getName());
                    }
                });
            }
        });
        addRow(codecRef[0]);

        addRow(toggleRow("IJK 边播边缓存", "边播放边缓存视频数据", hawk(HawkConfig.IJK_CACHE_PLAY, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.IJK_CACHE_PLAY, !hawk(HawkConfig.IJK_CACHE_PLAY, false));
            }
        }));

    }

    private void choosePlayer(final String key, final View row) {
        final ArrayList<Integer> types = PlayerHelper.getExistPlayerTypes();
        List<String> names = new ArrayList<>();
        int checked = 0;
        int current = hawk(key, 2);
        for (int i = 0; i < types.size(); i++) {
            names.add(PlayerHelper.getPlayerName(types.get(i)));
            if (types.get(i) == current) checked = i;
        }
        if (types.isEmpty()) {
            MobileUi.toast(getContext(), "暂无可用播放器");
            return;
        }
        MobileUi.singleChoice(requireContext(), "默认播放器", names, checked, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                Hawk.put(key, types.get(which));
                PlayerHelper.init();
                MobileSettingRow.setValue(row, PlayerHelper.getPlayerName(types.get(which)));
            }
        });
    }

    private List<String> scaleNames() {
        List<String> items = new ArrayList<>();
        for (int i = 0; i <= 5; i++) items.add(PlayerHelper.getScaleName(i));
        return items;
    }

    /* ---------------- 首页与推荐 ---------------- */

    private void buildHomeGroup() {
        addGroup("首页与推荐", "恢复默认", new Runnable() {
            @Override
            public void run() {
                resetGroupDefaults("首页与推荐");
            }
        });

        final View[] homeRecRef = new View[1];
        homeRecRef[0] = MobileSettingRow.row(requireContext(), "首页推荐数据", homeRecName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final List<String> names = homeRecNames();
                MobileUi.singleChoice(requireContext(), "首页推荐数据", names, hawk(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.HOME_REC, which);
                        MobileSettingRow.setValue(homeRecRef[0], names.get(which));
                        EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_REFRESH));
                    }
                });
            }
        });
        addRow(homeRecRef[0]);

        addRow(toggleRow("首页推荐多行显示", "关闭后首页推荐仅显示单行", hawk(HawkConfig.HOME_REC_STYLE, HawkConfig.DEFAULT_HOME_REC_STYLE), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.HOME_REC_STYLE, !hawk(HawkConfig.HOME_REC_STYLE, HawkConfig.DEFAULT_HOME_REC_STYLE));
                EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_REFRESH));
            }
        }));

        addRow(toggleRow("播放失败自动换线", "播放出错时自动切换同集其他线路", hawk(HawkConfig.AUTO_SWITCH_LINE, true), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.AUTO_SWITCH_LINE, !hawk(HawkConfig.AUTO_SWITCH_LINE, true));
            }
        }));
    }

    private List<String> homeRecNames() {
        List<String> names = new ArrayList<>();
        names.add("豆瓣热播");
        names.add("站点推荐");
        names.add("观看历史");
        return names;
    }

    private String homeRecName() {
        List<String> names = homeRecNames();
        int index = hawk(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC);
        return index >= 0 && index < names.size() ? names.get(index) : names.get(0);
    }

    /* ---------------- 历史与搜索 ---------------- */

    private void buildHistorySearchGroup() {
        addGroup("历史与搜索");

        final View[] historyNumRef = new View[1];
        historyNumRef[0] = MobileSettingRow.row(requireContext(), "历史记录保留数量", HistoryHelper.getHistoryNumName(hawk(HawkConfig.HISTORY_NUM, 0)), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final List<String> names = new ArrayList<>();
                names.add(HistoryHelper.getHistoryNumName(0));
                names.add(HistoryHelper.getHistoryNumName(1));
                names.add(HistoryHelper.getHistoryNumName(2));
                MobileUi.singleChoice(requireContext(), "历史记录保留数量", names, hawk(HawkConfig.HISTORY_NUM, 0), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.HISTORY_NUM, which);
                        MobileSettingRow.setValue(historyNumRef[0], names.get(which));
                    }
                });
            }
        });
        addRow(historyNumRef[0]);

        addRow(toggleRow("历史记录合并", "同一影片的多条观看记录合并展示", hawk(HawkConfig.HISTORY_MERGE, HawkConfig.DEFAULT_HISTORY_MERGE), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.HISTORY_MERGE, !hawk(HawkConfig.HISTORY_MERGE, HawkConfig.DEFAULT_HISTORY_MERGE));
            }
        }));

        final View[] searchViewRef = new View[1];
        searchViewRef[0] = MobileSettingRow.row(requireContext(), "搜索结果展示", searchViewName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                items.add("文字列表");
                items.add("缩略图");
                MobileUi.singleChoice(requireContext(), "搜索结果展示", items, hawk(HawkConfig.SEARCH_VIEW, HawkConfig.DEFAULT_SEARCH_VIEW), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.SEARCH_VIEW, which);
                        MobileSettingRow.setValue(searchViewRef[0], which == 0 ? "文字列表" : "缩略图");
                    }
                });
            }
        });
        addRow(searchViewRef[0]);

        addRow(toggleRow("模糊搜索模式", "保留相关结果并支持分词补搜，关闭后仅精确匹配", hawk(HawkConfig.FAST_SEARCH_MODE, true), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.FAST_SEARCH_MODE, !hawk(HawkConfig.FAST_SEARCH_MODE, true));
            }
        }));

        final int[] threadOptions = {6, 12, 16, 24, 32};
        final View[] searchThreadsRef = new View[1];
        searchThreadsRef[0] = MobileSettingRow.row(requireContext(), "搜索并发线程",
                searchThreadsName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int current = MobilePrefs.getInt(MobilePrefs.KEY_SEARCH_THREADS,
                        MobilePrefs.DEFAULT_SEARCH_THREADS);
                int checked = 1;
                for (int i = 0; i < threadOptions.length; i++) {
                    if (threadOptions[i] == current) {
                        checked = i;
                        break;
                    }
                }
                MobileUi.singleChoice(requireContext(), "搜索并发线程",
                        java.util.Arrays.asList(searchThreadsLabels()), checked, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(MobilePrefs.KEY_SEARCH_THREADS, threadOptions[which]);
                        MobileSettingRow.setValue(searchThreadsRef[0], searchThreadsName());
                    }
                });
            }
        });
        addRow(searchThreadsRef[0]);

        addRow(MobileSettingRow.row(requireContext(), "搜索源管理", "选择参与搜索的数据源", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseSearchSources();
            }
        }));

        addRow(MobileSettingRow.row(requireContext(), "清空搜索历史", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.confirmDanger(requireContext(), "清空搜索历史", "确定要清空全部搜索历史吗？", "清空", new Runnable() {
                    @Override
                    public void run() {
                        HistoryHelper.clearSearchHistory();
                        MobileUi.toast(getContext(), "搜索历史已清空");
                    }
                });
            }
        }));
    }

    private String searchViewName() {
        return hawk(HawkConfig.SEARCH_VIEW, HawkConfig.DEFAULT_SEARCH_VIEW) == 0 ? "文字列表" : "缩略图";
    }

    private static String[] searchThreadsLabels() {
        return new String[]{"6 线程（省流）", "12 线程（推荐）", "16 线程（较快）", "24 线程（快）", "32 线程（最快）"};
    }

    private String searchThreadsName() {
        int n = MobilePrefs.getInt(MobilePrefs.KEY_SEARCH_THREADS, MobilePrefs.DEFAULT_SEARCH_THREADS);
        String[] labels = searchThreadsLabels();
        int[] values = {6, 12, 16, 24, 32};
        for (int i = 0; i < values.length; i++) {
            if (values[i] == n) return labels[i];
        }
        return n + " 线程";
    }

    private void chooseSearchSources() {
        final List<SourceBean> sources = ApiConfig.get().getSearchSourceBeanList();
        if (sources.isEmpty()) {
            MobileUi.toast(getContext(), "暂无搜索源");
            return;
        }
        final HashMap<String, String> checkedMap = com.luoqi.mobile.util.MobileSearchHelper.getSourcesForSearch();
        final List<String> names = new ArrayList<>();
        final boolean[] checked = new boolean[sources.size()];
        for (int i = 0; i < sources.size(); i++) {
            names.add(sources.get(i).getName() == null ? sources.get(i).getKey() : sources.get(i).getName());
            checked[i] = checkedMap == null || checkedMap.isEmpty() || checkedMap.containsKey(sources.get(i).getKey());
        }
        MobileUi.multiChoice(requireContext(), "搜索源管理", names, checked, 2, new MobileUi.OnMultiChoice() {
            @Override
            public void onChoice(boolean[] states) {
                HashMap<String, String> map = new HashMap<>();
                boolean allChecked = true;
                for (int i = 0; i < states.length; i++) {
                    if (states[i]) map.put(sources.get(i).getKey(), "1");
                    else allChecked = false;
                }
                com.luoqi.mobile.util.MobileSearchHelper.putCheckedSources(map, allChecked);
                MobileUi.toast(getContext(), "搜索源已保存");
            }
        });
    }

    /* ---------------- 弹幕 ---------------- */

    private void buildDanmuGroup() {
        addGroup("弹幕", "恢复默认", new Runnable() {
            @Override
            public void run() {
                resetGroupDefaults("弹幕");
            }
        });

        addRow(toggleRow("弹幕总开关", "关闭后播放页不加载弹幕", DanmuHelper.isOpen(), new Runnable() {
            @Override
            public void run() {
                boolean open = !DanmuHelper.isOpen();
                DanmuHelper.setOpen(open);
                EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, open));
            }
        }));

        final View[] danmuApiRef = new View[1];
        danmuApiRef[0] = MobileSettingRow.row(requireContext(), "弹幕接口", danmuApiName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDanmuApiDialog(danmuApiRef[0]);
            }
        });
        addRow(danmuApiRef[0]);

        final View[] maxLineRef = new View[1];
        maxLineRef[0] = MobileSettingRow.row(requireContext(), "弹幕显示行数", String.valueOf(Math.min(DanmuHelper.getMaxLine(), 8)), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                for (int i = 1; i <= 8; i++) items.add(String.valueOf(i));
                int checked = Math.max(1, Math.min(DanmuHelper.getMaxLine(), 8)) - 1;
                MobileUi.singleChoice(requireContext(), "弹幕显示行数", items, checked, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        DanmuHelper.setMaxLine(which + 1);
                        MobileSettingRow.setValue(maxLineRef[0], String.valueOf(which + 1));
                        EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, DanmuHelper.isOpen()));
                    }
                });
            }
        });
        addRow(maxLineRef[0]);

        final View[] speedRef = new View[1];
        speedRef[0] = MobileSettingRow.row(requireContext(), "弹幕滚动速度", danmuSpeedName(DanmuHelper.getSpeed()), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> names = new ArrayList<>();
                for (String label : DANMU_SPEED_LABELS) names.add(label);
                int checked = nearestDanmuSpeed(DanmuHelper.getSpeed());
                MobileUi.singleChoice(requireContext(), "弹幕滚动速度", names, checked, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        DanmuHelper.setSpeed(DANMU_SPEED_VALUES[which]);
                        MobileSettingRow.setValue(speedRef[0], DANMU_SPEED_LABELS[which]);
                        EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, DanmuHelper.isOpen()));
                    }
                });
            }
        });
        addRow(speedRef[0]);

        final View[] alphaRef = new View[1];
        alphaRef[0] = MobileSettingRow.row(requireContext(), "弹幕透明度", String.valueOf(DanmuHelper.getAlpha()), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.input(requireContext(), "弹幕透明度", "范围 0.1 - 1.0", String.valueOf(DanmuHelper.getAlpha()), false, new MobileUi.OnText() {
                    @Override
                    public void onText(String text) {
                        try {
                            float value = Float.parseFloat(text);
                            if (value < 0.1f) value = 0.1f;
                            if (value > 1f) value = 1f;
                            DanmuHelper.setAlpha(value);
                            MobileSettingRow.setValue(alphaRef[0], String.valueOf(value));
                            EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, DanmuHelper.isOpen()));
                        } catch (Throwable t) {
                            MobileUi.toast(getContext(), "请输入数字");
                        }
                    }
                });
            }
        });
        addRow(alphaRef[0]);

        final View[] sizeScaleRef = new View[1];
        sizeScaleRef[0] = MobileSettingRow.row(requireContext(), "弹幕字号比例", String.valueOf(DanmuHelper.getSizeScale()), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.input(requireContext(), "弹幕字号比例", "范围 0.6 - 2.0", String.valueOf(DanmuHelper.getSizeScale()), false, new MobileUi.OnText() {
                    @Override
                    public void onText(String text) {
                        try {
                            float value = Float.parseFloat(text);
                            if (value < 0.6f) value = 0.6f;
                            if (value > 2f) value = 2f;
                            DanmuHelper.setSizeScale(value);
                            MobileSettingRow.setValue(sizeScaleRef[0], String.valueOf(value));
                            EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, DanmuHelper.isOpen()));
                        } catch (Throwable t) {
                            MobileUi.toast(getContext(), "请输入数字");
                        }
                    }
                });
            }
        });
        addRow(sizeScaleRef[0]);

        addRow(toggleRow("弹幕随机颜色", "弹幕随机使用不同颜色", DanmuHelper.useRandomColor(), new Runnable() {
            @Override
            public void run() {
                DanmuHelper.setRandomColor(!DanmuHelper.useRandomColor());
                EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, DanmuHelper.isOpen()));
            }
        }));
    }

    private String danmuApiName() {
        if (DanmakuApi.isUseDefault()) return "默认";
        String custom = hawk(HawkConfig.DANMU_API, "");
        if (!TextUtils.isEmpty(custom)) return "自定义";
        try {
            return ApiConfig.get().getDanmaku().isEmpty() ? "默认" : "接口配置";
        } catch (Throwable t) {
            return "默认";
        }
    }

    private void showDanmuApiDialog(final View row) {
        final List<String> actions = new ArrayList<>();
        actions.add("使用默认接口");
        actions.add("自定义弹幕接口");
        MobileUi.singleChoice(requireContext(), "弹幕接口", actions, DanmakuApi.isUseDefault() ? 0 : 1, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which == 0) {
                    DanmakuApi.setUseDefault(true);
                    MobileSettingRow.setValue(row, "默认");
                } else {
                    MobileUi.input(requireContext(), "自定义弹幕接口", "输入弹幕 API 地址", hawk(HawkConfig.DANMU_API, ""), false, new MobileUi.OnText() {
                        @Override
                        public void onText(String text) {
                            DanmakuApi.setUseDefault(false);
                            DanmakuApi.setCustomApi(text);
                            MobileSettingRow.setValue(row, TextUtils.isEmpty(text) ? "默认" : "自定义");
                        }
                    });
                }
            }
        });
    }

    /* ---------------- 字幕 ---------------- */

    private void buildSubtitleGroup() {
        addGroup("字幕");

        final View[] textSizeRef = new View[1];
        textSizeRef[0] = MobileSettingRow.row(requireContext(), "字幕字号", String.valueOf(SubtitleHelper.getTextSize(requireActivity())), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.input(requireContext(), "字幕字号", "范围 12 - 60", String.valueOf(SubtitleHelper.getTextSize(requireActivity())), true, new MobileUi.OnText() {
                    @Override
                    public void onText(String text) {
                        try {
                            int value = Integer.parseInt(text);
                            if (value < 12) value = 12;
                            if (value > 60) value = 60;
                            SubtitleHelper.setTextSize(value);
                            MobileSettingRow.setValue(textSizeRef[0], String.valueOf(value));
                            EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SUBTITLE_SIZE_CHANGE, value));
                        } catch (Throwable t) {
                            MobileUi.toast(getContext(), "请输入数字");
                        }
                    }
                });
            }
        });
        addRow(textSizeRef[0]);

        final View[] delayRef = new View[1];
        delayRef[0] = MobileSettingRow.row(requireContext(), "字幕时间延迟(ms)", String.valueOf(SubtitleHelper.getTimeDelay()), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.input(requireContext(), "字幕时间延迟", "单位毫秒，可为负数", String.valueOf(SubtitleHelper.getTimeDelay()), true, new MobileUi.OnText() {
                    @Override
                    public void onText(String text) {
                        try {
                            int value = Integer.parseInt(text);
                            SubtitleHelper.setTimeDelay(value);
                            MobileSettingRow.setValue(delayRef[0], String.valueOf(value));
                        } catch (Throwable t) {
                            MobileUi.toast(getContext(), "请输入数字");
                        }
                    }
                });
            }
        });
        addRow(delayRef[0]);
    }

    /* ---------------- 直播偏好 ---------------- */

    private void buildLivePreferenceGroup() {
        addGroup("直播偏好", "恢复默认", new Runnable() {
            @Override
            public void run() {
                resetGroupDefaults("直播偏好");
            }
        });

        addRow(toggleRow("显示当前时间", hawk(HawkConfig.LIVE_SHOW_TIME, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.LIVE_SHOW_TIME, !hawk(HawkConfig.LIVE_SHOW_TIME, false));
            }
        }));
        addRow(toggleRow("显示网速", hawk(HawkConfig.LIVE_SHOW_NET_SPEED, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.LIVE_SHOW_NET_SPEED, !hawk(HawkConfig.LIVE_SHOW_NET_SPEED, false));
            }
        }));
        addRow(toggleRow("显示分辨率", hawk(HawkConfig.LIVE_SHOW_RESOLUTION, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.LIVE_SHOW_RESOLUTION, !hawk(HawkConfig.LIVE_SHOW_RESOLUTION, false));
            }
        }));

        final View[] timeoutRef = new View[1];
        timeoutRef[0] = MobileSettingRow.row(requireContext(), "直播超时换源", timeoutName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final int[] values = {0, 1, 2, 3, 4};
                final List<String> names = timeoutNames();
                MobileUi.singleChoice(requireContext(), "直播超时换源", names, hawk(HawkConfig.LIVE_CONNECT_TIMEOUT, 1), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.LIVE_CONNECT_TIMEOUT, values[which]);
                        MobileSettingRow.setValue(timeoutRef[0], names.get(which));
                    }
                });
            }
        });
        addRow(timeoutRef[0]);
    }

    private List<String> timeoutNames() {
        List<String> names = new ArrayList<>();
        names.add("关闭");
        names.add("5 秒");
        names.add("10 秒");
        names.add("15 秒");
        names.add("20 秒");
        return names;
    }

    private String timeoutName() {
        List<String> names = timeoutNames();
        int index = hawk(HawkConfig.LIVE_CONNECT_TIMEOUT, 1);
        return index >= 0 && index < names.size() ? names.get(index) : names.get(1);
    }

    /* ---------------- 通用设置 ---------------- */

    private void buildGeneralGroup() {
        addGroup("外观");

        final View[] themeRef = new View[1];
        themeRef[0] = MobileSettingRow.row(requireContext(), "配色风格", MobileTheme.name(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showThemeStyleDialog(themeRef[0]);
            }
        });
        addRow(themeRef[0]);

        addGroup("数据与维护");

        addRow(MobileSettingRow.row(requireContext(), "数据备份与恢复", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBackupDialog();
            }
        }));

        addRow(MobileSettingRow.row(requireContext(), "清理图片缓存", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.confirmDanger(requireContext(), "清理图片缓存", "确定要清理全部图片缓存吗？", "清理", new Runnable() {
                    @Override
                    public void run() {
                        ImgUtil.clearCache();
                        MobileUi.toast(getContext(), "图片缓存已清理");
                    }
                });
            }
        }));

        addRow(MobileSettingRow.row(requireContext(), "清理播放缓存", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.confirmDanger(requireContext(), "清理播放缓存", "确定要清理全部播放缓存吗？", "清理", new Runnable() {
                    @Override
                    public void run() {
                        try {
                            ApiConfig.get().clearSpiderCache();
                        } catch (Throwable ignored) {
                        }
                        RoomDataManger.deleteCacheAll();
                        FileUtils.cleanPlayerCache();
                        // clearSpiderCache 会清空内存中的 jar/py/js 解析器，若不重新加载线路，
                        // 搜索源会因解析器未初始化而全部返回空结果（需手动重新加载才恢复）。
                        SourceViewModel.clearRuntimeCache();
                        MobileConfig.reset();
                        MobileUi.toast(getContext(), "播放缓存已清理，正在重新加载线路");
                        backToHomeAndRefresh(RefreshEvent.TYPE_API_URL_CHANGE,
                                hawk(HawkConfig.API_URL, ""));
                    }
                });
            }
        }));

        addGroup("重置");
        addRow(MobileSettingRow.row(requireContext(), "重置APP", "清空所有数据与配置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.confirmDanger(requireContext(), "重置APP",
                        "此操作会清空全部配置、历史、收藏与缓存，且不可恢复。确定继续吗？", "确定重置", new Runnable() {
                            @Override
                            public void run() {
                                MobileResetHelper.resetToFactory(requireContext());
                                MobileUi.toast(getContext(), "重置成功，即将重启应用");
                                MobileUi.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        MobileUi.restartApp(requireContext());
                                    }
                                });
                            }
                        });
            }
        }));

        addGroup("其他");

        addRow(MobileSettingRow.row(requireContext(), "关于", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.info(requireContext(), "关于",
                        "洛奇TV仅提供网络资源聚合展示服务，所有内容均来源于互联网公开渠道。"
                                + "本软件不参与任何内容的制作、上传、存储及分发行为。"
                                + "本软件仅供个人学习研究使用，请在安装后 24 小时内自行删除，请勿用于其他用途。");
            }
        }));

        addRow(MobileSettingRow.row(requireContext(), "当前版本",
                DefaultConfig.getAppVersionName(requireContext()), null));
    }

    private void showBackupDialog() {
        final List<String> actions = new ArrayList<>();
        actions.add("备份当前数据");
        actions.add("从备份恢复");
        actions.add("删除备份");
        MobileUi.singleChoice(requireContext(), "数据备份与恢复", actions, 0, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which == 0) {
                    MobileUi.toast(getContext(), MobileBackupHelper.backup());
                } else {
                    final List<String> backups = MobileBackupHelper.list();
                    if (backups.isEmpty()) {
                        MobileUi.toast(getContext(), "暂无备份");
                        return;
                    }
                    MobileUi.singleChoice(requireContext(), which == 1 ? "选择要恢复的备份" : "选择要删除的备份",
                            backups, 0, new MobileUi.OnChoice() {
                                @Override
                                public void onChoice(int index) {
                                    if (which == 1) {
                                        MobileUi.toast(getContext(), MobileBackupHelper.restore(requireContext(), backups.get(index)));
                                    } else {
                                        MobileBackupHelper.delete(backups.get(index));
                                        MobileUi.toast(getContext(), "备份已删除");
                                    }
                                }
                            });
                }
            }
        });
    }

    /* ---------------- 配色风格 ---------------- */

    private void showThemeStyleDialog(final View row) {
        final int[] styles = {MobileTheme.LIGHT, MobileTheme.DARK};
        List<String> labels = new ArrayList<>();
        labels.add("浅色（白色系）");
        labels.add("深色（黑色系）");
        int checked = MobileTheme.isLight() ? 0 : 1;
        MobileUi.singleChoice(requireContext(), "配色风格", labels, checked, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                int target = styles[which];
                if (target == MobileTheme.get()) return;
                // switchStyle 会持久化并调用 AppCompatDelegate.setDefaultNightMode，
                // 当前所有已启动的 Activity 会被系统按新配置自动重建，无需杀进程重启。
                MobileTheme.switchStyle(target);
                MobileSettingRow.setValue(row, MobileTheme.name());
                MobileUi.toast(getContext(), "已切换为" + MobileTheme.name());
            }
        });
    }

    /* ---------------- 通用开关行 ---------------- */

    private View toggleRow(String title, boolean checked, final Runnable onToggle) {
        return MobileSettingRow.switchRow(requireContext(), title, checked, onToggle);
    }

    private View toggleRow(String title, String subtitle, boolean checked, final Runnable onToggle) {
        return MobileSettingRow.switchRow(requireContext(), title, subtitle, checked, onToggle);
    }
}
