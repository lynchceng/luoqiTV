package com.luoqi.mobile.ui.fragment;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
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
import com.luoqi.mobile.util.MobilePrefs;
import com.luoqi.mobile.util.MobileResetHelper;
import com.luoqi.mobile.util.MobileSettingRow;
import com.luoqi.mobile.util.MobileTheme;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import tv.danmaku.ijk.media.player.IjkMediaPlayer;

/**
 * 手机端设置页：对齐 TV 端全部设置能力，所有设置行由代码生成到 settings_container。
 * 覆盖接口/线路、直播、播放器、首页推荐、历史、搜索、弹幕、字幕、直播偏好、DNS、调试、
 * 备份恢复、缓存清理、恢复出厂与工具入口。
 */
public class MobileSettingsFragment extends Fragment {
    private static final int REQUEST_LOCAL_CONFIG = 1001;

    private LinearLayout container;
    private boolean selectLocalLive;

    private static final int VIEW_MODULES = 0;
    private static final int VIEW_DETAIL = 1;
    private static final String STATE_VIEW = "mobile_settings_view";
    private static final String STATE_MODULE = "mobile_settings_module";

    // 与 TV 端设置页分组保持一致：数据源与线路 / 播放与画质 / 字幕与弹幕 / 通用设置
    private static final int MODULE_DATA = 1;
    private static final int MODULE_PLAYER = 2;
    private static final int MODULE_DANMU = 3;
    private static final int MODULE_GENERAL = 4;

    private int settingsView = VIEW_MODULES;
    private int currentModule = MODULE_DATA;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mobile_settings, parent, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        container = view.findViewById(R.id.settings_container);
        if (savedInstanceState != null) {
            settingsView = savedInstanceState.getInt(STATE_VIEW, VIEW_MODULES);
            currentModule = savedInstanceState.getInt(STATE_MODULE, MODULE_DATA);
        }
        view.setFocusableInTouchMode(true);
        view.requestFocus();
        view.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP
                        && settingsView == VIEW_DETAIL) {
                    backToModules();
                    return true;
                }
                return false;
            }
        });
        buildSettings();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_VIEW, settingsView);
        outState.putInt(STATE_MODULE, currentModule);
    }

    private void buildSettings() {
        if (container == null || !isAdded()) return;
        container.removeAllViews();
        try {
            if (settingsView == VIEW_DETAIL) {
                buildModuleDetail(currentModule);
            } else {
                buildModuleList();
            }
        } catch (Throwable t) {
            // 兜底：任何构建异常都不能让设置页只显示半截内容或整页空白。
            try {
                container.removeAllViews();
                container.addView(MobileSettingRow.row(requireContext(), "设置页加载异常",
                        String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()), null));
            } catch (Throwable ignored) {
            }
        }
    }

    private void buildModuleList() {
        container.addView(rootHeader());
        container.addView(MobileSettingRow.moduleCard(requireContext(), "数据源与线路",
                "点播/直播接口、线路、首页与搜索", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showModule(MODULE_DATA);
                    }
                }));
        container.addView(MobileSettingRow.moduleCard(requireContext(), "播放与画质",
                "播放器、解码、画面比例与直播偏好", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showModule(MODULE_PLAYER);
                    }
                }));
        container.addView(MobileSettingRow.moduleCard(requireContext(), "字幕与弹幕",
                "弹幕、字幕、安全 DNS", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showModule(MODULE_DANMU);
                    }
                }));
        container.addView(MobileSettingRow.moduleCard(requireContext(), "通用设置",
                "历史、缓存、备份、恢复出厂与调试", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showModule(MODULE_GENERAL);
                    }
                }));
    }

    private View rootHeader() {
        TextView title = new TextView(requireContext());
        title.setText("设置");
        title.setTextColor(requireContext().getResources().getColor(R.color.setting_text_primary));
        title.setTextSize(19);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setGravity(android.view.Gravity.CENTER);
        int pad = MobileUi.dp(requireContext(), 6);
        title.setPadding(pad, MobileUi.dp(requireContext(), 6), pad, MobileUi.dp(requireContext(), 10));
        return title;
    }

    private void showModule(int module) {
        currentModule = module;
        settingsView = VIEW_DETAIL;
        buildSettings();
        scrollToTop();
    }

    private void backToModules() {
        settingsView = VIEW_MODULES;
        buildSettings();
        scrollToTop();
    }

    /**
     * 供宿主 Activity 处理系统返回键：二级设置页返回一级设置页，
     * 一级设置页不拦截（交由 MainActivity 切回首页或退出）。
     */
    public boolean handleBackPressed() {
        if (settingsView == VIEW_DETAIL) {
            backToModules();
            return true;
        }
        return false;
    }

    private void scrollToTop() {
        View root = getView();
        if (root != null) {
            try {
                root.scrollTo(0, 0);
            } catch (Throwable ignored) {
            }
        }
    }

    private void buildModuleDetail(int module) {
        String title;
        switch (module) {
            case MODULE_PLAYER:
                title = "播放与画质";
                break;
            case MODULE_DANMU:
                title = "字幕与弹幕";
                break;
            case MODULE_GENERAL:
                title = "通用设置";
                break;
            case MODULE_DATA:
            default:
                title = "数据源与线路";
                break;
        }
        container.addView(MobileSettingRow.header(requireContext(), title,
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
            if (container != null) {
                container.addView(MobileSettingRow.row(requireContext(), "部分设置加载失败",
                        String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()), null));
            }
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

    /* ---------------- 接口与网络 ---------------- */

    private void buildNetworkGroup() {
        container.addView(MobileSettingRow.group(requireContext(), "接口与网络"));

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
        container.addView(apiUrlRef[0]);

        container.addView(MobileSettingRow.row(requireContext(), "接口历史 / 线路", "选择/管理历史地址", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showApiHistory();
            }
        }));

        container.addView(MobileSettingRow.row(requireContext(), "首页数据源", homeSourceName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseHomeSource();
            }
        }));

        container.addView(MobileSettingRow.row(requireContext(), "本地配置文件", "从 TVBox 目录选择", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseLocalConfig(false);
            }
        }));

        container.addView(MobileSettingRow.row(requireContext(), "默认解析", defaultParseName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseDefaultParse();
            }
        }));

        container.addView(MobileSettingRow.row(requireContext(), "解析内核", hawk(HawkConfig.PARSE_WEBVIEW, true) ? "系统自带" : "XWalkView", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                items.add("系统自带");
                items.add("XWalkView（低版本 Android）");
                MobileUi.singleChoice(requireContext(), "解析内核", items,
                        hawk(HawkConfig.PARSE_WEBVIEW, true) ? 0 : 1, new MobileUi.OnChoice() {
                            @Override
                            public void onChoice(int which) {
                                Hawk.put(HawkConfig.PARSE_WEBVIEW, which == 0);
                                buildSettings();
                            }
                        });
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
        container.addView(dnsRef[0]);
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
        MobileUi.singleChoice(requireContext(), "首页数据源", names, checked, 2, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                ApiConfig.get().setSourceBean(sites.get(which));
                SourceViewModel.clearRuntimeCache();
                buildSettings();
                MobileUi.toast(getContext(), "首页数据源已切换");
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
        if (parses != null) {
            for (int i = 0; i < parses.size(); i++) {
                ParseBean bean = parses.get(i);
                names.add(TextUtils.isEmpty(bean.getName()) ? "解析 " + (i + 1) : bean.getName());
                if (bean.isDefault()) checked = i + 1;
            }
        }
        MobileUi.singleChoice(requireContext(), "默认解析", names, checked, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                ApiConfig.get().setDefaultParse(which == 0 ? null : parses.get(which - 1));
                buildSettings();
                MobileUi.toast(getContext(), "默认解析已设置");
            }
        });
    }

    private String defaultParseName() {
        try {
            ParseBean bean = ApiConfig.get().getDefaultParse();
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
        container.addView(MobileSettingRow.group(requireContext(), "直播"));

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
        container.addView(liveUrlRef[0]);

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
        container.addView(epgUrlRef[0]);

        container.addView(MobileSettingRow.row(requireContext(), "直播本地配置文件", "从 TVBox 目录选择", new View.OnClickListener() {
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
        container.addView(livePlayerRef[0]);
    }

    /* ---------------- 播放器 ---------------- */

    private void buildPlayerGroup() {
        container.addView(MobileSettingRow.group(requireContext(), "播放器"));

        final View[] playerRef = new View[1];
        playerRef[0] = MobileSettingRow.row(requireContext(), "点播默认播放器", PlayerHelper.getPlayerName(hawk(HawkConfig.PLAY_TYPE, 2)), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choosePlayer(HawkConfig.PLAY_TYPE, playerRef[0]);
            }
        });
        container.addView(playerRef[0]);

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
        container.addView(renderRef[0]);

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
        container.addView(scaleRef[0]);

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
        container.addView(liveScaleRef[0]);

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
        container.addView(codecRef[0]);

        container.addView(toggleRow("IJK 边播边缓存", hawk(HawkConfig.IJK_CACHE_PLAY, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.IJK_CACHE_PLAY, !hawk(HawkConfig.IJK_CACHE_PLAY, false));
            }
        }));

        final View[] stepRef = new View[1];
        stepRef[0] = MobileSettingRow.row(requireContext(), "快进/快退步长", stepName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final int[] values = {10, 20, 30, 60};
                List<String> names = new ArrayList<>();
                for (int value : values) names.add(value + " 秒");
                int checked = 0;
                int current = hawk(HawkConfig.PLAY_TIME_STEP, 10);
                for (int i = 0; i < values.length; i++) if (values[i] == current) checked = i;
                MobileUi.singleChoice(requireContext(), "快进/快退步长", names, checked, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.PLAY_TIME_STEP, values[which]);
                        MobileSettingRow.setValue(stepRef[0], values[which] + " 秒");
                    }
                });
            }
        });
        container.addView(stepRef[0]);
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

    private String stepName() {
        return hawk(HawkConfig.PLAY_TIME_STEP, 10) + " 秒";
    }

    /* ---------------- 首页与推荐 ---------------- */

    private void buildHomeGroup() {
        container.addView(MobileSettingRow.group(requireContext(), "首页与推荐"));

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
        container.addView(homeRecRef[0]);

        container.addView(toggleRow("首页推荐多行显示", hawk(HawkConfig.HOME_REC_STYLE, HawkConfig.DEFAULT_HOME_REC_STYLE), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.HOME_REC_STYLE, !hawk(HawkConfig.HOME_REC_STYLE, HawkConfig.DEFAULT_HOME_REC_STYLE));
                EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_REFRESH));
            }
        }));

        final View[] defaultShowRef = new View[1];
        defaultShowRef[0] = MobileSettingRow.row(requireContext(), "下次启动默认进入", hawk(HawkConfig.DEFAULT_LOAD_LIVE, false) ? "直播" : "点播", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                items.add("点播首页");
                items.add("直播");
                MobileUi.singleChoice(requireContext(), "下次启动默认进入", items,
                        hawk(HawkConfig.DEFAULT_LOAD_LIVE, false) ? 1 : 0, new MobileUi.OnChoice() {
                            @Override
                            public void onChoice(int which) {
                                Hawk.put(HawkConfig.DEFAULT_LOAD_LIVE, which == 1);
                                MobileSettingRow.setValue(defaultShowRef[0], which == 1 ? "直播" : "点播");
                            }
                        });
            }
        });
        container.addView(defaultShowRef[0]);

        container.addView(toggleRow("详情页预览播放", hawk(HawkConfig.SHOW_PREVIEW, true), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.SHOW_PREVIEW, !hawk(HawkConfig.SHOW_PREVIEW, true));
            }
        }));

        container.addView(toggleRow("M3U8 去广告", hawk(HawkConfig.M3U8_PURIFY, HawkConfig.DEFAULT_M3U8_PURIFY), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.M3U8_PURIFY, !hawk(HawkConfig.M3U8_PURIFY, HawkConfig.DEFAULT_M3U8_PURIFY));
            }
        }));

        container.addView(toggleRow("播放失败自动换线", hawk(HawkConfig.AUTO_SWITCH_LINE, true), new Runnable() {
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
        container.addView(MobileSettingRow.group(requireContext(), "历史与搜索"));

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
        container.addView(historyNumRef[0]);

        container.addView(toggleRow("历史记录合并", hawk(HawkConfig.HISTORY_MERGE, HawkConfig.DEFAULT_HISTORY_MERGE), new Runnable() {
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
        container.addView(searchViewRef[0]);

        container.addView(toggleRow("聚合搜索模式", hawk(HawkConfig.FAST_SEARCH_MODE, true), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.FAST_SEARCH_MODE, !hawk(HawkConfig.FAST_SEARCH_MODE, true));
            }
        }));

        container.addView(MobileSettingRow.row(requireContext(), "搜索源管理", "选择参与搜索的数据源", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseSearchSources();
            }
        }));

        container.addView(MobileSettingRow.row(requireContext(), "清空搜索历史", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.confirm(requireContext(), "清空搜索历史", "确定要清空全部搜索历史吗？", "清空", new Runnable() {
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

    private void chooseSearchSources() {
        final List<SourceBean> sources = ApiConfig.get().getSearchSourceBeanList();
        if (sources.isEmpty()) {
            MobileUi.toast(getContext(), "暂无搜索源");
            return;
        }
        final java.util.HashMap<String, String> checkedMap = com.luoqi.mobile.util.MobileSearchHelper.getSourcesForSearch();
        final List<String> names = new ArrayList<>();
        final boolean[] checked = new boolean[sources.size()];
        for (int i = 0; i < sources.size(); i++) {
            names.add(sources.get(i).getName() == null ? sources.get(i).getKey() : sources.get(i).getName());
            checked[i] = checkedMap == null || checkedMap.isEmpty() || checkedMap.containsKey(sources.get(i).getKey());
        }
        MobileUi.multiChoice(requireContext(), "搜索源管理", names, checked, 2, new MobileUi.OnMultiChoice() {
            @Override
            public void onChoice(boolean[] states) {
                java.util.HashMap<String, String> map = new java.util.HashMap<>();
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
        container.addView(MobileSettingRow.group(requireContext(), "弹幕"));

        container.addView(toggleRow("弹幕总开关", DanmuHelper.isOpen(), new Runnable() {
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
        container.addView(danmuApiRef[0]);

        final View[] maxLineRef = new View[1];
        maxLineRef[0] = MobileSettingRow.row(requireContext(), "弹幕显示行数", String.valueOf(DanmuHelper.getMaxLine()), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> items = new ArrayList<>();
                for (int i = 1; i <= 15; i++) items.add(String.valueOf(i));
                MobileUi.singleChoice(requireContext(), "弹幕显示行数", items, DanmuHelper.getMaxLine() - 1, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        DanmuHelper.setMaxLine(which + 1);
                        MobileSettingRow.setValue(maxLineRef[0], String.valueOf(which + 1));
                        EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, DanmuHelper.isOpen()));
                    }
                });
            }
        });
        container.addView(maxLineRef[0]);

        final View[] speedRef = new View[1];
        speedRef[0] = MobileSettingRow.row(requireContext(), "弹幕滚动速度", String.valueOf(DanmuHelper.getSpeed()), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.input(requireContext(), "弹幕滚动速度", "范围 1.0 - 10.0", String.valueOf(DanmuHelper.getSpeed()), false, new MobileUi.OnText() {
                    @Override
                    public void onText(String text) {
                        try {
                            float value = Float.parseFloat(text);
                            if (value < 1f) value = 1f;
                            if (value > 10f) value = 10f;
                            DanmuHelper.setSpeed(value);
                            MobileSettingRow.setValue(speedRef[0], String.valueOf(value));
                            EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, DanmuHelper.isOpen()));
                        } catch (Throwable t) {
                            MobileUi.toast(getContext(), "请输入数字");
                        }
                    }
                });
            }
        });
        container.addView(speedRef[0]);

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
        container.addView(alphaRef[0]);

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
        container.addView(sizeScaleRef[0]);

        container.addView(toggleRow("弹幕随机颜色", DanmuHelper.useRandomColor(), new Runnable() {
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
        container.addView(MobileSettingRow.group(requireContext(), "字幕"));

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
        container.addView(textSizeRef[0]);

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
        container.addView(delayRef[0]);

        final View[] exoScaleRef = new View[1];
        exoScaleRef[0] = MobileSettingRow.row(requireContext(), "EXO 字幕缩放(%)", String.valueOf(SubtitleHelper.getExoSubtitleScale()), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.input(requireContext(), "EXO 字幕缩放", "范围 50 - 200", String.valueOf(SubtitleHelper.getExoSubtitleScale()), true, new MobileUi.OnText() {
                    @Override
                    public void onText(String text) {
                        try {
                            int value = Integer.parseInt(text);
                            if (value < 50) value = 50;
                            if (value > 200) value = 200;
                            SubtitleHelper.setExoSubtitleScale(value);
                            MobileSettingRow.setValue(exoScaleRef[0], String.valueOf(value));
                        } catch (Throwable t) {
                            MobileUi.toast(getContext(), "请输入数字");
                        }
                    }
                });
            }
        });
        container.addView(exoScaleRef[0]);

        final View[] exoPositionRef = new View[1];
        exoPositionRef[0] = MobileSettingRow.row(requireContext(), "EXO 字幕位置", String.valueOf(SubtitleHelper.getExoSubtitlePosition()), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.input(requireContext(), "EXO 字幕位置", "范围 0.0 - 1.0", String.valueOf(SubtitleHelper.getExoSubtitlePosition()), false, new MobileUi.OnText() {
                    @Override
                    public void onText(String text) {
                        try {
                            float value = Float.parseFloat(text);
                            if (value < 0f) value = 0f;
                            if (value > 1f) value = 1f;
                            SubtitleHelper.setExoSubtitlePosition(value);
                            MobileSettingRow.setValue(exoPositionRef[0], String.valueOf(value));
                        } catch (Throwable t) {
                            MobileUi.toast(getContext(), "请输入数字");
                        }
                    }
                });
            }
        });
        container.addView(exoPositionRef[0]);
    }

    /* ---------------- 直播偏好 ---------------- */

    private void buildLivePreferenceGroup() {
        container.addView(MobileSettingRow.group(requireContext(), "直播偏好"));

        container.addView(toggleRow("显示当前时间", hawk(HawkConfig.LIVE_SHOW_TIME, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.LIVE_SHOW_TIME, !hawk(HawkConfig.LIVE_SHOW_TIME, false));
            }
        }));
        container.addView(toggleRow("显示网速", hawk(HawkConfig.LIVE_SHOW_NET_SPEED, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.LIVE_SHOW_NET_SPEED, !hawk(HawkConfig.LIVE_SHOW_NET_SPEED, false));
            }
        }));
        container.addView(toggleRow("显示分辨率", hawk(HawkConfig.LIVE_SHOW_RESOLUTION, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.LIVE_SHOW_RESOLUTION, !hawk(HawkConfig.LIVE_SHOW_RESOLUTION, false));
            }
        }));
        container.addView(toggleRow("频道换台反转", hawk(HawkConfig.LIVE_CHANNEL_REVERSE, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.LIVE_CHANNEL_REVERSE, !hawk(HawkConfig.LIVE_CHANNEL_REVERSE, false));
            }
        }));
        container.addView(toggleRow("跨分组换台", hawk(HawkConfig.LIVE_CROSS_GROUP, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.LIVE_CROSS_GROUP, !hawk(HawkConfig.LIVE_CROSS_GROUP, false));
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
        container.addView(timeoutRef[0]);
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
        container.addView(MobileSettingRow.group(requireContext(), "外观"));

        final View[] themeRef = new View[1];
        themeRef[0] = MobileSettingRow.row(requireContext(), "配色风格", MobileTheme.name(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showThemeStyleDialog(themeRef[0]);
            }
        });
        container.addView(themeRef[0]);

        container.addView(MobileSettingRow.group(requireContext(), "数据与维护"));

        container.addView(MobileSettingRow.row(requireContext(), "数据备份与恢复", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBackupDialog();
            }
        }));

        container.addView(MobileSettingRow.row(requireContext(), "清理图片缓存", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ImgUtil.clearCache();
                MobileUi.toast(getContext(), "图片缓存已清理");
            }
        }));

        container.addView(MobileSettingRow.row(requireContext(), "清理播放缓存", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.confirm(requireContext(), "清理播放缓存", "确定要清理全部播放与蜘蛛缓存吗？", "清理", new Runnable() {
                    @Override
                    public void run() {
                        try {
                            ApiConfig.get().clearSpiderCache();
                        } catch (Throwable ignored) {
                        }
                        RoomDataManger.deleteCacheAll();
                        FileUtils.cleanPlayerCache();
                        MobileUi.toast(getContext(), "播放缓存已清理");
                    }
                });
            }
        }));

        container.addView(MobileSettingRow.row(requireContext(), "恢复出厂设置", "清空所有数据与配置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.confirm(requireContext(), "恢复出厂设置",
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

        container.addView(MobileSettingRow.group(requireContext(), "其他"));

        container.addView(toggleRow("调试模式", hawk(HawkConfig.DEBUG_OPEN, false), new Runnable() {
            @Override
            public void run() {
                Hawk.put(HawkConfig.DEBUG_OPEN, !hawk(HawkConfig.DEBUG_OPEN, false));
            }
        }));

        container.addView(MobileSettingRow.row(requireContext(), "当前版本",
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
}
