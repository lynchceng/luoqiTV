package com.luoqi.mobile.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.AbsXml;
import com.github.tvbox.osc.bean.Movie;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.SourceFilterAdapter;
import com.luoqi.mobile.adapter.VideoGridAdapter;
import com.luoqi.mobile.adapter.WordAdapter;
import com.luoqi.mobile.util.MobileConfig;
import com.luoqi.mobile.util.MobileSearchHelper;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 手机端搜索页：顶部搜索框 + 搜索历史；搜索时左侧为搜索源筛选列表（全部显示 / 各搜索源），右侧为 2 列结果网格。
 */
public class MobileSearchActivity extends BaseMobileActivity {
    private static final String EXTRA_TITLE = "title";
    private static final int MAX_HISTORY_SHOW = 12;
    private static final long SEARCH_TIMEOUT_MS = 25000L;

    private EditText etSearch;
    private RecyclerView rvHistory;
    private RecyclerView rvResults;
    private RecyclerView rvSources;
    private TextView tvStatus;
    private TextView tvSection;
    private TextView tvResultCount;
    private View historyView;
    private View resultView;
    private View sourcePanel;

    private SourceViewModel sourceViewModel;
    private WordAdapter wordAdapter;
    private VideoGridAdapter resultAdapter;
    private SourceFilterAdapter sourceFilterAdapter;

    private final List<SourceBean> sources = new ArrayList<>();
    /** 左侧筛选栏仅展示有搜索结果的源。 */
    private final List<SourceBean> visibleSources = new ArrayList<>();
    private final List<Movie.Video> results = new ArrayList<>();
    private final Map<String, List<Movie.Video>> sourceResults = new HashMap<>();
    private final Set<String> seenIds = new HashSet<>();
    private final Set<String> finishedSources = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService searchExecutor;
    private String currentToken = "";
    private String selectedSourceKey = null;
    private int pendingCount = 0;
    private int totalSources = 0;
    private boolean configReady = false;
    private String pendingWord;
    private boolean destroyed = false;
    private RecyclerView rvHotWords;
    private WordAdapter hotWordAdapter;
    private TextView btnViewMode;
    private TextView btnFastSearch;
    private boolean thumbView;
    private boolean fastSearch;

    private final Runnable timeoutRunnable = new Runnable() {
        @Override
        public void run() {
            pendingCount = 0;
            finishSearch();
        }
    };

    public static Intent createIntent(Context context, String title) {
        Intent intent = new Intent(context, MobileSearchActivity.class);
        intent.putExtra(EXTRA_TITLE, title == null ? "" : title);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mobile_search);
        EventBus.getDefault().register(this);
        sourceViewModel = new ViewModelProvider(this).get(SourceViewModel.class);
        initViews();
        loadHistory();
        String title = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_TITLE);
        if (!TextUtils.isEmpty(title)) {
            title = title.trim();
            etSearch.setText(title);
            etSearch.setSelection(title.length());
            pendingWord = title;
        }
        MobileConfig.ensure(this, new MobileConfig.Callback() {
            @Override
            public void onReady(boolean hasConfig) {
                if (destroyed) return;
                configReady = true;
                if (!hasConfig) {
                    showHistoryView();
                    MobileUi.toast(MobileSearchActivity.this, "请先在「设置」中填写接口地址");
                    return;
                }
                if (!TextUtils.isEmpty(pendingWord)) {
                    String word = pendingWord;
                    pendingWord = null;
                    doSearch(word);
                }
            }
        });
    }

    private void initViews() {
        ImageView ivBack = findViewById(R.id.iv_back);
        etSearch = findViewById(R.id.et_search);
        TextView tvDoSearch = findViewById(R.id.tv_do_search);
        tvSection = findViewById(R.id.tv_section);
        rvHistory = findViewById(R.id.rv_history);
        rvResults = findViewById(R.id.rv_results);
        rvSources = findViewById(R.id.rv_sources);
        tvStatus = findViewById(R.id.tv_status);
        tvResultCount = findViewById(R.id.tv_result_count);
        historyView = findViewById(R.id.history_view);
        resultView = findViewById(R.id.result_view);
        sourcePanel = findViewById(R.id.source_panel);

        ivBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        tvDoSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestSearch(etSearch.getText().toString());
            }
        });
        etSearch.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    requestSearch(etSearch.getText().toString());
                    return true;
                }
                return false;
            }
        });

        wordAdapter = new WordAdapter();
        rvHistory.setLayoutManager(new GridLayoutManager(this, 3));
        rvHistory.setAdapter(wordAdapter);
        wordAdapter.setOnItemClickListener(new WordAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(String word) {
                requestSearch(word);
            }
        });

        resultAdapter = new VideoGridAdapter();
        rvResults.setLayoutManager(new GridLayoutManager(this, 2));
        rvResults.setAdapter(resultAdapter);
        resultAdapter.setOnItemClickListener(new VideoGridAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Movie.Video video) {
                if (video == null) return;
                startActivity(MobileDetailActivity.createIntent(MobileSearchActivity.this, video.sourceKey, video.id, video.name, video.pic));
            }
        });

        sourceFilterAdapter = new SourceFilterAdapter();
        rvSources.setLayoutManager(new LinearLayoutManager(this));
        rvSources.setAdapter(sourceFilterAdapter);
        sourceFilterAdapter.setOnItemClickListener(new SourceFilterAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                selectSource(position);
            }
        });

        tvSection.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (historyView.getVisibility() != View.VISIBLE) return;
                ArrayList<String> history = Hawk.get(HawkConfig.SEARCH_HISTORY, new ArrayList<String>());
                if (history == null || history.isEmpty()) return;
                HistoryHelper.clearSearchHistory();
                loadHistory();
                MobileUi.toast(MobileSearchActivity.this, "已清空搜索历史");
            }
        });
        initToolbar();
    }

    /** 搜索页工具栏：搜索源选择、视图切换、聚合搜索、清空历史、热门词。 */
    private void initToolbar() {
        thumbView = Hawk.get(HawkConfig.SEARCH_VIEW, HawkConfig.DEFAULT_SEARCH_VIEW) == 1;
        fastSearch = Hawk.get(HawkConfig.FAST_SEARCH_MODE, true);
        applyViewMode();
        btnViewMode = findViewById(R.id.btn_view_mode);
        btnFastSearch = findViewById(R.id.btn_fast_search);
        updateToolLabels();

        bindClick(R.id.btn_source_select, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSourceSelectDialog();
            }
        });
        btnViewMode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                thumbView = !thumbView;
                Hawk.put(HawkConfig.SEARCH_VIEW, thumbView ? 1 : 0);
                applyViewMode();
                updateToolLabels();
            }
        });
        btnFastSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fastSearch = !fastSearch;
                Hawk.put(HawkConfig.FAST_SEARCH_MODE, fastSearch);
                updateToolLabels();
                MobileUi.toast(MobileSearchActivity.this, fastSearch ? "已开启聚合搜索" : "已关闭聚合搜索");
            }
        });
        bindClick(R.id.tv_clear_history, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HistoryHelper.clearSearchHistory();
                loadHistory();
                MobileUi.toast(MobileSearchActivity.this, "搜索历史已清空");
            }
        });

        rvHotWords = findViewById(R.id.rv_hot_words);
        if (rvHotWords != null) {
            hotWordAdapter = new WordAdapter();
            rvHotWords.setLayoutManager(new GridLayoutManager(this, 3));
            rvHotWords.setAdapter(hotWordAdapter);
            hotWordAdapter.setOnItemClickListener(new WordAdapter.OnItemClickListener() {
                @Override
                public void onItemClick(String word) {
                    requestSearch(word);
                }
            });
            loadHotWords();
        }
    }

    private void bindClick(int id, View.OnClickListener l) {
        View v = findViewById(id);
        if (v != null) v.setOnClickListener(l);
    }

    private void applyViewMode() {
        if (rvResults == null) return;
        rvResults.setLayoutManager(new GridLayoutManager(this, thumbView ? 2 : 1));
        if (resultAdapter != null) resultAdapter.setData(new ArrayList<Movie.Video>(results));
    }

    private void updateToolLabels() {
        if (btnViewMode != null) btnViewMode.setText(thumbView ? R.string.mobile_list_view : R.string.mobile_thumb_view);
        if (btnFastSearch != null) btnFastSearch.setText(fastSearch ? R.string.mobile_fast_search : R.string.mobile_normal_search);
    }

    /** 热门词：优先接口下发 hotWords，否则用最近搜索历史。 */
    private void loadHotWords() {
        ArrayList<String> history = Hawk.get(HawkConfig.SEARCH_HISTORY, new ArrayList<String>());
        if (hotWordAdapter != null) hotWordAdapter.setData(history == null ? new ArrayList<String>() : history);
    }

    /** 搜索源勾选：使用 MobileSearchHelper 的按接口分组存储格式。 */
    private void showSourceSelectDialog() {
        final List<SourceBean> all = ApiConfig.get().getSearchSourceBeanList();
        if (all == null || all.isEmpty()) {
            MobileUi.toast(this, "暂无搜索源");
            return;
        }
        final HashMap<String, String> checkedMap = MobileSearchHelper.getSourcesForSearch();
        List<String> names = new ArrayList<>();
        final boolean[] checked = new boolean[all.size()];
        for (int i = 0; i < all.size(); i++) {
            SourceBean bean = all.get(i);
            names.add(TextUtils.isEmpty(bean.getName()) ? bean.getKey() : bean.getName());
            checked[i] = checkedMap == null || checkedMap.isEmpty() || checkedMap.containsKey(bean.getKey());
        }
        MobileUi.multiChoice(this, "搜索源", names, checked, new MobileUi.OnMultiChoice() {
            @Override
            public void onChoice(boolean[] states) {
                HashMap<String, String> map = new HashMap<>();
                boolean allChecked = true;
                for (int i = 0; i < states.length; i++) {
                    if (states[i]) map.put(all.get(i).getKey(), "1");
                    else allChecked = false;
                }
                MobileSearchHelper.putCheckedSources(map, allChecked);
                MobileUi.toast(MobileSearchActivity.this, "搜索源已保存");
            }
        });
    }

    private void loadHistory() {
        ArrayList<String> history = Hawk.get(HawkConfig.SEARCH_HISTORY, new ArrayList<String>());
        if (history == null) history = new ArrayList<>();
        List<String> show = history;
        if (history.size() > MAX_HISTORY_SHOW) {
            show = new ArrayList<>(history.subList(0, MAX_HISTORY_SHOW));
        }
        wordAdapter.setData(show);
        tvSection.setText(history.isEmpty() ? "搜索历史（暂无）" : "搜索历史（点击清空）");
    }

    private void requestSearch(String word) {
        String wd = word == null ? "" : word.trim();
        if (wd.isEmpty()) {
            showHistoryView();
            return;
        }
        if (!configReady) {
            pendingWord = wd;
            return;
        }
        doSearch(wd);
    }

    private void showHistoryView() {
        resultView.setVisibility(View.GONE);
        historyView.setVisibility(View.VISIBLE);
        loadHistory();
    }

    private void showResultView() {
        historyView.setVisibility(View.GONE);
        resultView.setVisibility(View.VISIBLE);
    }

    private void doSearch(String wd) {
        hideKeyboard();
        etSearch.setText(wd);
        etSearch.setSelection(wd.length());
        HistoryHelper.setSearchHistory(wd);

        handler.removeCallbacks(timeoutRunnable);
        shutdownExecutor();

        results.clear();
        seenIds.clear();
        finishedSources.clear();
        sourceResults.clear();
        selectedSourceKey = null;
        resultAdapter.setData(new ArrayList<Movie.Video>());
        currentToken = String.valueOf(System.currentTimeMillis());

        sources.clear();
        HashMap<String, String> selected = MobileSearchHelper.getSourcesForSearch();
        for (SourceBean bean : ApiConfig.get().getSearchSourceBeanList()) {
            if (bean == null || !bean.isSearchable()) continue;
            if (selected != null && !selected.isEmpty() && !selected.containsKey(bean.getKey())) continue;
            sources.add(bean);
        }
        showResultView();
        visibleSources.clear();
        sourceFilterAdapter.setData(new ArrayList<String>(), 0);
        if (sourcePanel != null) sourcePanel.setVisibility(View.GONE);

        if (sources.isEmpty()) {
            totalSources = 0;
            pendingCount = 0;
            updateResultCount();
            showStatus("没有可用的搜索源，请检查接口配置");
            return;
        }
        totalSources = sources.size();
        pendingCount = totalSources;
        updateResultCount();
        showStatus("正在搜索…");

        final String token = currentToken;
        searchExecutor = Executors.newFixedThreadPool(Math.min(4, sources.size()));
        for (final SourceBean bean : sources) {
            searchExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        sourceViewModel.getSearch(bean.getKey(), wd, token);
                    } catch (Throwable th) {
                        // 单个源异常不影响整体搜索，超时兜底会结束搜索
                    }
                }
            });
        }
        handler.postDelayed(timeoutRunnable, SEARCH_TIMEOUT_MS);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onSearchResult(RefreshEvent event) {
        if (event == null || event.type != RefreshEvent.TYPE_SEARCH_RESULT) return;
        AbsXml absXml = event.obj instanceof AbsXml ? (AbsXml) event.obj : null;
        if (absXml == null) return;
        if (TextUtils.isEmpty(currentToken) || !currentToken.equals(absXml.searchToken)) return;
        String key = absXml.sourceKey == null ? "" : absXml.sourceKey;
        if (!finishedSources.add(key)) return;
        List<Movie.Video> sourceList = new ArrayList<>();
        if (absXml.movie != null && absXml.movie.videoList != null) {
            for (Movie.Video video : absXml.movie.videoList) {
                if (video == null) continue;
                if (video.sourceKey == null) video.sourceKey = key;
                String id = key + "|" + video.id;
                if (seenIds.add(id)) {
                    results.add(video);
                    sourceList.add(video);
                }
            }
        }
        sourceResults.put(key, sourceList);
        if (pendingCount > 0) pendingCount--;
        rebuildSourceFilter();
        updateResultCount();
        if (pendingCount <= 0) {
            finishSearch();
        } else {
            refreshDisplayedResults();
        }
    }

    /** 重建左侧筛选栏：只保留有搜索结果的源，无结果时隐藏左栏。 */
    private void rebuildSourceFilter() {
        visibleSources.clear();
        for (SourceBean bean : sources) {
            List<Movie.Video> list = sourceResults.get(bean.getKey());
            if (list != null && !list.isEmpty()) {
                visibleSources.add(bean);
            }
        }
        if (visibleSources.isEmpty()) {
            sourceFilterAdapter.setData(new ArrayList<String>(), 0);
            if (sourcePanel != null) sourcePanel.setVisibility(View.GONE);
            return;
        }
        if (sourcePanel != null) sourcePanel.setVisibility(View.VISIBLE);
        boolean showAll = visibleSources.size() > 1;
        List<String> filterNames = new ArrayList<>();
        if (showAll) filterNames.add("全部显示");
        for (SourceBean bean : visibleSources) {
            filterNames.add(TextUtils.isEmpty(bean.getName()) ? bean.getKey() : bean.getName());
        }
        int selected = 0;
        if (selectedSourceKey != null) {
            for (int i = 0; i < visibleSources.size(); i++) {
                if (TextUtils.equals(selectedSourceKey, visibleSources.get(i).getKey())) {
                    selected = (showAll ? 1 : 0) + i;
                    break;
                }
            }
        }
        sourceFilterAdapter.setData(filterNames, selected);
    }

    private void selectSource(int position) {
        boolean showAll = visibleSources.size() > 1;
        int offset = showAll ? 1 : 0;
        if (showAll && position == 0) {
            selectedSourceKey = null;
        } else if (position - offset >= 0 && position - offset < visibleSources.size()) {
            selectedSourceKey = visibleSources.get(position - offset).getKey();
        } else {
            return;
        }
        sourceFilterAdapter.setSelectedIndex(position);
        refreshDisplayedResults();
    }

    private void refreshDisplayedResults() {
        List<Movie.Video> display;
        if (selectedSourceKey == null) {
            display = results;
        } else {
            List<Movie.Video> list = sourceResults.get(selectedSourceKey);
            display = list == null ? new ArrayList<Movie.Video>() : list;
        }
        resultAdapter.setData(display);
        if (display.isEmpty()) {
            if (pendingCount > 0) {
                showStatus("正在搜索…");
            } else {
                showStatus("未找到相关内容");
            }
        } else {
            tvStatus.setVisibility(View.GONE);
            rvResults.setVisibility(View.VISIBLE);
        }
    }

    private void updateResultCount() {
        if (tvResultCount != null) {
            tvResultCount.setText("搜索(" + finishedSources.size() + "/" + totalSources + ")");
        }
    }

    private void finishSearch() {
        handler.removeCallbacks(timeoutRunnable);
        shutdownExecutor();
        updateResultCount();
        refreshDisplayedResults();
    }

    private void showStatus(String text) {
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
        rvResults.setVisibility(View.GONE);
    }

    private void shutdownExecutor() {
        try {
            if (searchExecutor != null) {
                searchExecutor.shutdownNow();
                searchExecutor = null;
            }
        } catch (Throwable ignored) {
        }
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && etSearch != null) {
                imm.hideSoftInputFromWindow(etSearch.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        shutdownExecutor();
        try {
            EventBus.getDefault().unregister(this);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
