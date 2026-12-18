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
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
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
import com.luoqi.mobile.adapter.VideoGridAdapter;
import com.luoqi.mobile.adapter.WordAdapter;
import com.luoqi.mobile.util.MobileConfig;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 手机端搜索页：系统输入法输入关键词，聚合搜索全部可用搜索源，展示搜索历史与结果网格。
 */
public class MobileSearchActivity extends BaseMobileActivity {
    private static final String EXTRA_TITLE = "title";
    private static final int MAX_HISTORY_SHOW = 12;
    private static final long SEARCH_TIMEOUT_MS = 25000L;

    private EditText etSearch;
    private RecyclerView rvHistory;
    private RecyclerView rvResults;
    private TextView tvStatus;
    private TextView tvSection;

    private SourceViewModel sourceViewModel;
    private WordAdapter wordAdapter;
    private VideoGridAdapter resultAdapter;
    private final List<Movie.Video> results = new ArrayList<>();
    private final Set<String> seenIds = new HashSet<>();
    private final Set<String> finishedSources = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService searchExecutor;
    private String currentToken = "";
    private int pendingCount = 0;
    private boolean configReady = false;
    private String pendingWord;
    private boolean destroyed = false;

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
        sourceViewModel = new androidx.lifecycle.ViewModelProvider(this).get(SourceViewModel.class);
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
                    showStatus("请先在「设置」中填写接口地址");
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
        tvStatus = findViewById(R.id.tv_status);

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
        rvResults.setLayoutManager(new GridLayoutManager(this, 3));
        rvResults.setAdapter(resultAdapter);
        resultAdapter.setOnItemClickListener(new VideoGridAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Movie.Video video) {
                if (video == null) return;
                startActivity(MobileDetailActivity.createIntent(MobileSearchActivity.this, video.sourceKey, video.id, video.name, video.pic));
            }
        });

        tvSection.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (rvHistory.getVisibility() != View.VISIBLE) return;
                ArrayList<String> history = Hawk.get(HawkConfig.SEARCH_HISTORY, new ArrayList<String>());
                if (history == null || history.isEmpty()) return;
                HistoryHelper.clearSearchHistory();
                loadHistory();
                MobileUi.toast(MobileSearchActivity.this, "已清空搜索历史");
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
        tvSection.setVisibility(View.VISIBLE);
        rvHistory.setVisibility(View.VISIBLE);
        rvResults.setVisibility(View.GONE);
        tvStatus.setText("输入关键词开始搜索");
        tvStatus.setVisibility(View.VISIBLE);
        loadHistory();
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
        resultAdapter.setData(results);
        currentToken = String.valueOf(System.currentTimeMillis());

        final List<SourceBean> sources = new ArrayList<>();
        for (SourceBean bean : ApiConfig.get().getSearchSourceBeanList()) {
            if (bean != null && bean.isSearchable()) {
                sources.add(bean);
            }
        }
        if (sources.isEmpty()) {
            tvSection.setVisibility(View.VISIBLE);
            rvHistory.setVisibility(View.GONE);
            showStatus("没有可用的搜索源，请检查接口配置");
            return;
        }
        pendingCount = sources.size();
        tvSection.setText("搜索结果");
        tvSection.setVisibility(View.VISIBLE);
        rvHistory.setVisibility(View.GONE);
        rvResults.setVisibility(View.GONE);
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
        if (absXml.movie != null && absXml.movie.videoList != null) {
            for (Movie.Video video : absXml.movie.videoList) {
                if (video == null) continue;
                if (video.sourceKey == null) video.sourceKey = key;
                String id = key + "|" + video.id;
                if (seenIds.add(id)) {
                    results.add(video);
                }
            }
        }
        if (!results.isEmpty()) {
            resultAdapter.setData(results);
            tvStatus.setVisibility(View.GONE);
            rvResults.setVisibility(View.VISIBLE);
        }
        if (pendingCount > 0) pendingCount--;
        if (pendingCount <= 0) {
            finishSearch();
        }
    }

    private void finishSearch() {
        handler.removeCallbacks(timeoutRunnable);
        shutdownExecutor();
        if (results.isEmpty()) {
            showStatus("未找到相关内容");
        } else {
            resultAdapter.setData(results);
            tvStatus.setVisibility(View.GONE);
            rvResults.setVisibility(View.VISIBLE);
        }
    }

    private void showStatus(String text) {
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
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
