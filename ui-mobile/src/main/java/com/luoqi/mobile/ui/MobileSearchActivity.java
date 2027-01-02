package com.luoqi.mobile.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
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
import com.luoqi.mobile.adapter.SearchVideoAdapter;
import com.luoqi.mobile.adapter.SourceFilterAdapter;
import com.luoqi.mobile.util.MobileConfig;
import com.luoqi.mobile.util.MobileHotWordHelper;
import com.luoqi.mobile.util.MobilePrefs;
import com.luoqi.mobile.util.MobileSearchHelper;
import com.luoqi.mobile.util.MobileSuggestHelper;
import com.luoqi.mobile.util.MobileUi;
import com.luoqi.mobile.widget.MobileFlowLayout;
import com.lzy.okgo.OkGo;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 手机端搜索页：顶部搜索框 + 搜索历史；搜索时左侧为搜索源筛选列表（全部显示 / 各搜索源），右侧为 2 列结果网格。
 */
public class MobileSearchActivity extends BaseMobileActivity {
    private static final String EXTRA_TITLE = "title";
    private static final int MAX_HISTORY_SHOW = 15;
    /** 热门搜索榜单展示词条数（每行 2 个，共 10 行，带 1~20 序号）。 */
    private static final int MAX_HOT_WORDS_SHOW = 20;
    /** 猜你想搜最多展示词条数（每行 2 个，共 10 行）。 */
    private static final int MAX_SUGGEST_SHOW = 20;
    private static final long SUGGEST_DEBOUNCE_MS = 120L;
    // 参考 CatTV 的并发增量搜索：默认 12 并发（设置可调 6~32），1.5 秒让出槽位、1 秒补位、20 秒单源超时。
    private static final int SEARCH_MAX_THREAD_COUNT = 32;
    private static final long SEARCH_NEXT_BATCH_MS = 1500L;
    private static final long SEARCH_PUMP_MS = 1000L;
    private static final long SEARCH_SITE_TIMEOUT_MS = 20000L;

    private int getSearchThreadCount() {
        return Math.max(4, Math.min(SEARCH_MAX_THREAD_COUNT,
                MobilePrefs.getInt(MobilePrefs.KEY_SEARCH_THREADS, MobilePrefs.DEFAULT_SEARCH_THREADS)));
    }

    private EditText etSearch;
    private MobileFlowLayout historyFlow;
    private LinearLayout hotRankList;
    private TextView tvHotCardTip;
    private RecyclerView rvResults;
    private RecyclerView rvSources;
    private TextView tvStatus;
    private TextView tvSection;
    private TextView tvResultCount;
    private View historyView;
    private View resultView;
    private View sourcePanel;
    private View suggestView;
    private LinearLayout suggestList;
    private int suggestSeq = 0;
    private boolean suppressSuggest;

    private SourceViewModel sourceViewModel;
    private SearchVideoAdapter resultAdapter;
    private SourceFilterAdapter sourceFilterAdapter;

    private final List<SourceBean> sources = new ArrayList<>();
    /** 左侧筛选栏仅展示有搜索结果的源。 */
    private final List<SourceBean> visibleSources = new ArrayList<>();
    private final List<Movie.Video> results = new ArrayList<>();
    private final Map<String, List<Movie.Video>> sourceResults = new HashMap<>();
    private final Set<String> finishedSources = new HashSet<>();
    /** 各源结果到达序号：左侧源列表按 CatTV 的「先返回先展示」排序。 */
    private final Map<String, Integer> sourceArriveSeq = new HashMap<>();
    private int arriveSeq = 0;
    private final Set<String> pendingSearchKeys = Collections.synchronizedSet(new HashSet<String>());
    private final List<SourceBean> waitingSearchTasks = Collections.synchronizedList(new ArrayList<SourceBean>());
    private final Set<String> startedSearchKeys = Collections.synchronizedSet(new HashSet<String>());
    private final Set<String> releasedSearchKeys = Collections.synchronizedSet(new HashSet<String>());
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService searchExecutor;
    private ScheduledExecutorService searchTimeoutExecutor;
    private final AtomicInteger searchTokenSeq = new AtomicInteger(0);
    private volatile String currentToken = "";
    private volatile String currentSearchWord = "";
    private String selectedSourceKey = null;
    private int pendingCount = 0;
    private int totalSources = 0;
    private boolean configReady = false;
    private String pendingWord;
    private boolean destroyed = false;
    private ImageView btnViewMode;
    private TextView btnFastSearch;
    private boolean thumbView;
    /** true=模糊搜索（分词补搜 + 保留相关结果），false=精确搜索（仅保留标题匹配关键词的结果）。 */
    private boolean fuzzySearch;
    /** 各源原始结果（未过滤），用于过滤后全局无结果时降级展示，避免译名/别名搜索搜不到内容。 */
    private final Map<String, List<Movie.Video>> rawSourceResults = new HashMap<>();
    /** 兜底补搜期间临时展示原始结果的源，补搜完成后替换为过滤结果。 */
    private final Set<String> provisionalSourceKeys = new HashSet<>();
    /** 模糊模式下的分词兜底词，原词在某源无相关结果时用该词再补搜一次。 */
    private String fallbackWord = "";
    /** 已用兜底词补搜过的源，避免同一源重复补搜。 */
    private final Set<String> fallbackSearchedKeys = new HashSet<>();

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
            suppressSuggest = true;
            etSearch.setText(title);
            suppressSuggest = false;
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
        ImageView ivDoSearch = findViewById(R.id.iv_do_search);
        final ImageView ivClearInput = findViewById(R.id.iv_clear_input);
        tvSection = findViewById(R.id.tv_section);
        historyFlow = findViewById(R.id.flow_history);
        hotRankList = findViewById(R.id.hot_rank_list);
        tvHotCardTip = findViewById(R.id.tv_hot_card_tip);
        rvResults = findViewById(R.id.rv_results);
        rvSources = findViewById(R.id.rv_sources);
        tvStatus = findViewById(R.id.tv_status);
        tvResultCount = findViewById(R.id.tv_result_count);
        historyView = findViewById(R.id.history_view);
        resultView = findViewById(R.id.result_view);
        sourcePanel = findViewById(R.id.source_panel);
        suggestView = findViewById(R.id.suggest_view);
        suggestList = findViewById(R.id.suggest_list);

        int iconColor = ContextCompat.getColor(this, R.color.mobile_text_primary);
        ivBack.setColorFilter(iconColor);
        ImageView viewModeIcon = findViewById(R.id.btn_view_mode);
        if (viewModeIcon != null) viewModeIcon.setColorFilter(iconColor);
        ImageView sourceSelectIcon = findViewById(R.id.btn_source_select);
        if (sourceSelectIcon != null) sourceSelectIcon.setColorFilter(iconColor);
        if (ivDoSearch != null) ivDoSearch.setColorFilter(iconColor);
        int hintIconColor = ContextCompat.getColor(this, R.color.mobile_text_hint);
        if (ivClearInput != null) ivClearInput.setColorFilter(hintIconColor);

        ivBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        if (ivDoSearch != null) {
            ivDoSearch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    requestSearch(etSearch.getText().toString());
                }
            });
        }
        if (ivClearInput != null) {
            ivClearInput.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    etSearch.setText("");
                    etSearch.requestFocus();
                }
            });
        }
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (ivClearInput != null) {
                    ivClearInput.setVisibility(TextUtils.isEmpty(s) ? View.GONE : View.VISIBLE);
                }
                scheduleSuggest(s == null ? "" : s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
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

        resultAdapter = new SearchVideoAdapter();
        rvResults.setLayoutManager(new GridLayoutManager(this, 2));
        rvResults.setAdapter(resultAdapter);
        resultAdapter.setOnItemClickListener(new SearchVideoAdapter.OnItemClickListener() {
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

        initToolbar();
    }

    /** 搜索页工具栏：搜索源选择、视图切换、模糊开关、清空历史。 */
    private void initToolbar() {
        thumbView = MobilePrefs.getInt(HawkConfig.SEARCH_VIEW, HawkConfig.DEFAULT_SEARCH_VIEW) == 1;
        fuzzySearch = MobilePrefs.getBool(HawkConfig.FAST_SEARCH_MODE, true);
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
                fuzzySearch = !fuzzySearch;
                Hawk.put(HawkConfig.FAST_SEARCH_MODE, fuzzySearch);
                updateToolLabels();
                MobileUi.toast(MobileSearchActivity.this, fuzzySearch ? "已切换为模糊搜索" : "已切换为精确搜索");
                // 已有搜索结果时立即按新模式重搜，让开关切换可见生效
                if (resultView != null && resultView.getVisibility() == View.VISIBLE
                        && !TextUtils.isEmpty(currentSearchWord)) {
                    doSearch(currentSearchWord);
                }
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
        loadHotWords();
    }

    private void bindClick(int id, View.OnClickListener l) {
        View v = findViewById(id);
        if (v != null) v.setOnClickListener(l);
    }

    private void applyViewMode() {
        if (rvResults == null) return;
        if (resultAdapter != null) resultAdapter.setListMode(!thumbView);
        rvResults.setLayoutManager(new GridLayoutManager(this, thumbView ? 2 : 1));
        if (resultAdapter != null) resultAdapter.setData(currentDisplayResults());
    }

    private void updateToolLabels() {
        if (btnViewMode != null) {
            btnViewMode.setImageResource(thumbView ? R.drawable.ic_mobile_grid : R.drawable.ic_mobile_list);
            btnViewMode.setContentDescription(thumbView ? "切换为列表" : "切换为网格");
        }
        if (btnFastSearch != null) {
            btnFastSearch.setText(fuzzySearch ? "模糊" : "精确");
            btnFastSearch.setBackgroundResource(fuzzySearch
                    ? R.drawable.mobile_bg_search_chip_on : R.drawable.mobile_bg_search_chip);
            btnFastSearch.setTextColor(ContextCompat.getColor(this,
                    fuzzySearch ? R.color.mobile_primary : R.color.mobile_text_secondary));
            btnFastSearch.setContentDescription(fuzzySearch ? "当前模糊搜索，点击切换为精确搜索" : "当前精确搜索，点击切换为模糊搜索");
        }
    }

    /** 热门搜索榜单：对齐 TV 端热词逻辑（豆瓣热门剧集 + 默认热词兜底），每行 2 个并显示 1~20 序号。 */
    private void loadHotWords() {
        MobileHotWordHelper.fetch(new MobileHotWordHelper.Callback() {
            @Override
            public void onResult(List<String> words) {
                if (tvHotCardTip != null) {
                    tvHotCardTip.setText("热搜榜");
                }
                List<String> show = words == null ? new ArrayList<String>() : words;
                if (show.size() > MAX_HOT_WORDS_SHOW) {
                    show = new ArrayList<>(show.subList(0, MAX_HOT_WORDS_SHOW));
                }
                try {
                    fillHotRankList(hotRankList, show);
                } catch (Throwable ignored) {
                    // 热词渲染失败不应影响搜索页可用性
                }
            }
        });
    }

    /** 解析主题中的可点击按压背景资源 ID（不能直接把 attr ID 传给 setBackgroundResource）。 */
    private int resolveSelectableBgRes() {
        try {
            TypedValue out = new TypedValue();
            if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true)
                    && out.resourceId != 0) {
                return out.resourceId;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    /** 热搜榜：每行 2 项，按行优先排列（左 1 / 右 2，左 3 / 右 4 ...），蓝色序号 + 单行省略词条。 */
    private void fillHotRankList(LinearLayout container, List<String> words) {
        if (container == null) return;
        container.removeAllViews();
        if (words == null || words.isEmpty()) return;
        int rowGap = MobileUi.dp(this, 1);
        int itemHeight = MobileUi.dp(this, 34);
        int numWidth = MobileUi.dp(this, 22);
        int gap = MobileUi.dp(this, 5);
        int padH = MobileUi.dp(this, 4);
        int numColor = ContextCompat.getColor(this, R.color.mobile_primary);
        int textColor = ContextCompat.getColor(this, R.color.mobile_text_primary);
        int selectableBgRes = resolveSelectableBgRes();
        int total = Math.min(words.size(), MAX_HOT_WORDS_SHOW);
        for (int i = 0; i < total; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, itemHeight);
            if (i > 0) rowLp.topMargin = rowGap;
            row.setLayoutParams(rowLp);

            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            row.addView(createHotRankItem(words.get(i), i + 1,
                    numWidth, gap, padH, numColor, textColor, selectableBgRes), cellLp);
            if (i + 1 < total) {
                row.addView(createHotRankItem(words.get(i + 1), i + 2,
                        numWidth, gap, padH, numColor, textColor, selectableBgRes), cellLp);
            } else {
                row.addView(new View(this), cellLp);
            }
            container.addView(row);
        }
    }

    private View createHotRankItem(final String word, int index, int numWidth, int gap,
                                   int padH, int numColor, int textColor, int selectableBgRes) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(padH, 0, padH, 0);
        if (selectableBgRes != 0) {
            item.setBackgroundResource(selectableBgRes);
        } else {
            item.setBackgroundColor(Color.TRANSPARENT);
        }

        TextView tvNum = new TextView(this);
        tvNum.setText(String.valueOf(index));
        tvNum.setTextSize(12.5f);
        tvNum.setTypeface(null, Typeface.BOLD);
        tvNum.setTextColor(numColor);
        tvNum.setGravity(Gravity.CENTER);
        item.addView(tvNum, new LinearLayout.LayoutParams(numWidth,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView tvWord = new TextView(this);
        tvWord.setText(word);
        tvWord.setTextSize(13f);
        tvWord.setTextColor(textColor);
        tvWord.setSingleLine(true);
        tvWord.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams wordLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        wordLp.leftMargin = gap;
        item.addView(tvWord, wordLp);

        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestSearch(word);
            }
        });
        return item;
    }

    /** 输入关键词后延迟请求联想词，避免每敲一个字都发请求。 */
    private void scheduleSuggest(final String text) {
        if (suppressSuggest) return;
        suggestSeq++;
        // 取消上一条在途联想请求与延迟任务，只保留当前输入对应的回调
        MobileSuggestHelper.cancel();
        handler.removeCallbacks(suggestRunnable);
        String wd = text == null ? "" : text.trim();
        if (TextUtils.isEmpty(wd)) {
            boolean suggestVisible = suggestView != null && suggestView.getVisibility() == View.VISIBLE;
            boolean resultVisible = resultView != null && resultView.getVisibility() == View.VISIBLE;
            hideSuggestView();
            if (suggestVisible || resultVisible) {
                showHistoryView();
            }
            return;
        }
        suggestRunnable = new Runnable() {
            @Override
            public void run() {
                updateSuggestions(wd);
            }
        };
        handler.postDelayed(suggestRunnable, SUGGEST_DEBOUNCE_MS);
    }

    private Runnable suggestRunnable;

    private void hideSuggestView() {
        suggestSeq++;
        MobileSuggestHelper.cancel();
        handler.removeCallbacks(suggestRunnable);
        if (suggestView != null) suggestView.setVisibility(View.GONE);
    }

    private void updateSuggestions(final String wd) {
        if (destroyed || TextUtils.isEmpty(wd)) return;
        final int seq = ++suggestSeq;
        if (suggestView != null) suggestView.setVisibility(View.VISIBLE);
        if (historyView != null) historyView.setVisibility(View.GONE);
        if (resultView != null) resultView.setVisibility(View.GONE);
        MobileSuggestHelper.fetch(wd, new MobileSuggestHelper.Callback() {
            @Override
            public void onResult(List<String> words) {
                if (destroyed || seq != suggestSeq) return;
                fillSuggestList(words);
            }
        });
    }

    /** 猜你想搜：每行 2 项纯文字词条，样式与热搜榜一致（无图标、无胶囊背景、无表格线）。 */
    private void fillSuggestList(List<String> words) {
        if (suggestList == null) return;
        suggestList.removeAllViews();
        if (words == null || words.isEmpty()) {
            hideSuggestView();
            if (historyView != null) historyView.setVisibility(View.VISIBLE);
            return;
        }
        int total = Math.min(words.size(), MAX_SUGGEST_SHOW);
        int itemHeight = MobileUi.dp(this, 34);
        int rowGap = MobileUi.dp(this, 1);
        int padH = MobileUi.dp(this, 6);
        int textColor = ContextCompat.getColor(this, R.color.mobile_text_primary);
        int selectableBgRes = resolveSelectableBgRes();
        for (int i = 0; i < total; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, itemHeight);
            if (i > 0) rowLp.topMargin = rowGap;
            row.setLayoutParams(rowLp);

            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            row.addView(createSuggestItem(words.get(i), padH, textColor, selectableBgRes), cellLp);
            if (i + 1 < total) {
                row.addView(createSuggestItem(words.get(i + 1), padH, textColor, selectableBgRes), cellLp);
            } else {
                row.addView(new View(this), cellLp);
            }
            suggestList.addView(row);
        }
    }

    private View createSuggestItem(final String word, int padH, int textColor, int selectableBgRes) {
        TextView tv = new TextView(this);
        tv.setText(word);
        tv.setTextSize(13f);
        tv.setTextColor(textColor);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(padH, 0, padH, 0);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        if (selectableBgRes != 0) {
            tv.setBackgroundResource(selectableBgRes);
        } else {
            tv.setBackgroundColor(Color.TRANSPARENT);
        }
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestSearch(word);
            }
        });
        return tv;
    }

    /** 流式词条：用于搜索历史。 */
    private void fillFlow(MobileFlowLayout flow, List<String> words) {
        fillFlow(flow, words, 12, 7, 12.5f);
    }

    /** 紧凑可配流式词条：padHDp/padVDp 为词条内边距，textSizeSp 为字号。 */
    private void fillFlow(MobileFlowLayout flow, List<String> words,
                          int padHDp, int padVDp, float textSizeSp) {
        if (flow == null) return;
        flow.removeAllViews();
        if (words == null || words.isEmpty()) return;
        int padH = MobileUi.dp(this, padHDp);
        int padV = MobileUi.dp(this, padVDp);
        int maxWidth = getResources().getDisplayMetrics().widthPixels - MobileUi.dp(this, 80);
        for (final String word : words) {
            if (TextUtils.isEmpty(word)) continue;
            TextView tv = new TextView(this);
            tv.setText(word);
            tv.setTextSize(textSizeSp);
            tv.setTextColor(ContextCompat.getColor(this, R.color.mobile_text_primary));
            tv.setBackgroundResource(R.drawable.mobile_bg_history_chip);
            tv.setPadding(padH, padV, padH, padV);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setMaxWidth(maxWidth);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    requestSearch(word);
                }
            });
            flow.addView(tv);
        }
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
        MobileUi.multiChoice(this, "搜索源", names, checked, 2, new MobileUi.OnMultiChoice() {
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
        fillFlow(historyFlow, show);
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
        hideSuggestView();
        resultView.setVisibility(View.GONE);
        historyView.setVisibility(View.VISIBLE);
        loadHistory();
    }

    private void showResultView() {
        hideSuggestView();
        historyView.setVisibility(View.GONE);
        resultView.setVisibility(View.VISIBLE);
    }

    private void doSearch(String wd) {
        hideSuggestView();
        hideKeyboard();
        suppressSuggest = true;
        etSearch.setText(wd);
        suppressSuggest = false;
        etSearch.setSelection(wd.length());
        HistoryHelper.setSearchHistory(wd);

        shutdownSearch();

        results.clear();
        finishedSources.clear();
        sourceArriveSeq.clear();
        arriveSeq = 0;
        sourceResults.clear();
        rawSourceResults.clear();
        provisionalSourceKeys.clear();
        fallbackSearchedKeys.clear();
        selectedSourceKey = null;
        resultAdapter.setData(new ArrayList<Movie.Video>());
        currentSearchWord = wd;
        // 模糊模式：预先算出分词兜底词；精确模式只搜原词
        fallbackWord = fuzzySearch ? MobileSearchHelper.fallbackSearchWord(wd) : "";
        currentToken = String.valueOf(searchTokenSeq.incrementAndGet());

        synchronized (pendingSearchKeys) {
            pendingSearchKeys.clear();
        }
        synchronized (waitingSearchTasks) {
            waitingSearchTasks.clear();
        }
        startedSearchKeys.clear();
        releasedSearchKeys.clear();

        sources.clear();
        HashMap<String, String> selected = MobileSearchHelper.getSourcesForSearch();
        // 与 TV 端一致：遍历全部源（首页源置顶），过滤不可搜索与未勾选的源，
        // 避免缓存列表或顺序差异导致可搜索源数量比 TV 少。
        List<SourceBean> allSources = new ArrayList<>(ApiConfig.get().getSourceBeanList());
        SourceBean home = ApiConfig.get().getHomeSourceBean();
        if (home != null) {
            allSources.remove(home);
            allSources.add(0, home);
        }
        for (SourceBean bean : allSources) {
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
        for (SourceBean bean : sources) {
            pendingSearchKeys.add(bean.getKey());
            waitingSearchTasks.add(bean);
        }
        updateResultCount();
        showStatus("正在搜索… 0/" + totalSources + " 个源");

        final String token = currentToken;
        searchExecutor = createSearchExecutor();
        searchTimeoutExecutor = Executors.newSingleThreadScheduledExecutor();
        startNextSearchBatch(token);
        startSearchPump(token);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onSearchResult(RefreshEvent event) {
        if (event == null || event.type != RefreshEvent.TYPE_SEARCH_RESULT) return;
        AbsXml absXml = event.obj instanceof AbsXml ? (AbsXml) event.obj : null;
        if (absXml == null) return;
        if (!isCurrentToken(absXml.searchToken)) return;
        String key = absXml.sourceKey == null ? "" : absXml.sourceKey;
        if (!isSearchPending(key, absXml.searchToken)) return;

        List<Movie.Video> raw = new ArrayList<>();
        if (absXml.movie != null && absXml.movie.videoList != null) {
            for (Movie.Video video : absXml.movie.videoList) {
                if (video == null) continue;
                if (video.sourceKey == null) video.sourceKey = key;
                raw.add(video);
            }
        }
        rawSourceResults.put(key, raw);
        // 与 TV 端一致：单源结果先按相关度排序；再按模式过滤低质量结果（标题与搜索词不相关的条目）。
        List<Movie.Video> relevant = MobileSearchHelper.filterSearchResults(raw, currentSearchWord, fuzzySearch);
        // 模糊模式：原词在该源没有相关结果时，用分词主词兜底补搜一次（保持 pending，等待补搜结果）
        if (relevant.isEmpty() && fuzzySearch && !TextUtils.isEmpty(fallbackWord)
                && !fallbackSearchedKeys.contains(key)) {
            fallbackSearchedKeys.add(key);
            if (submitSearchTaskByKey(key, absXml.searchToken, fallbackWord)) {
                // 不等补搜和后续站点：先把该源已返回的原始结果放出来，左侧站点与右侧影片立即可点
                if (!raw.isEmpty()) {
                    provisionalSourceKeys.add(key);
                    sourceArriveSeq.put(key, ++arriveSeq);
                    sourceResults.put(key,
                            MobileSearchHelper.sortSearchResults(raw, currentSearchWord, fuzzySearch));
                    rebuildAggregatedResults();
                    rebuildSourceFilter();
                    updateResultCount();
                    refreshDisplayedResults();
                }
                return;
            }
        }
        if (!markSearchFinished(key)) return;
        sourceArriveSeq.put(key, ++arriveSeq);
        releaseSearchSlotAndStartNext(key, absXml.searchToken);

        provisionalSourceKeys.remove(key);
        List<Movie.Video> sourceList = new ArrayList<>(relevant);
        sourceResults.put(key, sourceList);
        rebuildAggregatedResults();
        pendingCount = pendingSearchKeys.size();
        rebuildSourceFilter();
        updateResultCount();
        if (pendingCount <= 0) {
            finishSearch();
        } else {
            refreshDisplayedResults();
        }
    }

    /** 由各源当前结果重建聚合列表，避免增量替换时重复/遗漏条目。 */
    private void rebuildAggregatedResults() {
        results.clear();
        for (SourceBean bean : sources) {
            List<Movie.Video> list = sourceResults.get(bean.getKey());
            if (list != null) results.addAll(list);
        }
    }

    /* ---------------- 搜索调度（与 TV 端一致的并发/超时策略） ---------------- */

    private ExecutorService createSearchExecutor() {
        return new ThreadPoolExecutor(0, SEARCH_MAX_THREAD_COUNT, 30L, TimeUnit.SECONDS,
                new SynchronousQueue<Runnable>());
    }

    private boolean isCurrentToken(String token) {
        return !TextUtils.isEmpty(token) && token.equals(currentToken);
    }

    private boolean isSearchPending(String key, String token) {
        if (!isCurrentToken(token) || TextUtils.isEmpty(key)) return false;
        synchronized (pendingSearchKeys) {
            return pendingSearchKeys.contains(key);
        }
    }

    private boolean markSearchFinished(String key) {
        if (TextUtils.isEmpty(key)) return false;
        synchronized (pendingSearchKeys) {
            if (!pendingSearchKeys.remove(key)) return false;
        }
        finishedSources.add(key);
        pendingCount = pendingSearchKeys.size();
        return true;
    }

    private boolean releaseSearchSlot(String key, String token) {
        if (!isCurrentToken(token) || TextUtils.isEmpty(key)) return false;
        return releasedSearchKeys.add(key);
    }

    private void releaseSearchSlotAndStartNext(String key, String token) {
        if (releaseSearchSlot(key, token)) {
            startNextSearchTask(token);
        }
    }

    private int getWaitingSearchCount() {
        synchronized (waitingSearchTasks) {
            return waitingSearchTasks.size();
        }
    }

    private void startNextSearchBatch(String token) {
        int count = getSearchThreadCount();
        for (int i = 0; i < count; i++) {
            if (!startNextSearchTask(token)) return;
        }
    }

    private boolean startNextSearchTask(String token) {
        if (!isCurrentToken(token)) return false;
        SourceBean bean = takeNextSearchTask(token);
        if (bean == null) return false;
        if (!submitSearchTask(bean, token, currentSearchWord)) {
            startedSearchKeys.remove(bean.getKey());
            synchronized (waitingSearchTasks) {
                waitingSearchTasks.add(0, bean);
            }
            return false;
        }
        return true;
    }

    private SourceBean takeNextSearchTask(String token) {
        synchronized (waitingSearchTasks) {
            while (!waitingSearchTasks.isEmpty()) {
                SourceBean bean = waitingSearchTasks.remove(0);
                if (bean == null) continue;
                if (!isSearchPending(bean.getKey(), token) || !startedSearchKeys.add(bean.getKey())) {
                    continue;
                }
                return bean;
            }
        }
        return null;
    }

    private boolean submitSearchTask(final SourceBean bean, final String token, final String word) {
        if (bean == null) return false;
        return submitSearchTaskByKey(bean.getKey(), token, word);
    }

    private boolean submitSearchTaskByKey(final String key, final String token, final String word) {
        if (TextUtils.isEmpty(key)) return false;
        if (!isSearchPending(key, token)) return false;
        if (searchExecutor == null || searchExecutor.isShutdown()) return false;
        try {
            searchExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    if (!isSearchPending(key, token)) return;
                    try {
                        sourceViewModel.getSearch(key, word, token);
                    } catch (Throwable th) {
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (!isCurrentToken(token)) return;
                                if (markSearchFinished(key)) {
                                    releaseSearchSlotAndStartNext(key, token);
                                    finishSearchIfDone();
                                }
                            }
                        });
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            return false;
        }
        scheduleSearchAdvance(key, token);
        scheduleSearchTimeout(key, token);
        return true;
    }

    private void scheduleSearchAdvance(final String key, final String token) {
        if (searchTimeoutExecutor == null) return;
        try {
            searchTimeoutExecutor.schedule(new Runnable() {
                @Override
                public void run() {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isCurrentToken(token)) return;
                            if (isSearchPending(key, token) && releaseSearchSlot(key, token)) {
                                startNextSearchTask(token);
                            }
                        }
                    });
                }
            }, SEARCH_NEXT_BATCH_MS, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
        }
    }

    private void scheduleSearchTimeout(final String key, final String token) {
        if (searchTimeoutExecutor == null) return;
        try {
            searchTimeoutExecutor.schedule(new Runnable() {
                @Override
                public void run() {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isCurrentToken(token)) return;
                            if (markSearchFinished(key)) {
                                releaseSearchSlotAndStartNext(key, token);
                                finishSearchIfDone();
                            }
                        }
                    });
                }
            }, SEARCH_SITE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
        }
    }

    /** 定时补位：部分源异常/卡住时持续把等待队列中的源补进线程池，避免漏搜。 */
    private void startSearchPump(final String token) {
        if (searchTimeoutExecutor == null) return;
        try {
            searchTimeoutExecutor.scheduleWithFixedDelay(new Runnable() {
                @Override
                public void run() {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isCurrentToken(token)) return;
                            if (getWaitingSearchCount() > 0) {
                                startNextSearchBatch(token);
                            }
                        }
                    });
                }
            }, SEARCH_PUMP_MS, SEARCH_PUMP_MS, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
        }
    }

    private void finishSearchIfDone() {
        if (!pendingSearchKeys.isEmpty()) return;
        finishSearch();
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
        // 与 CatTV SearchHits.sources 一致：有结果的源按响应到达先后排序（快源在前）
        Collections.sort(visibleSources, new Comparator<SourceBean>() {
            @Override
            public int compare(SourceBean left, SourceBean right) {
                Integer l = sourceArriveSeq.get(left.getKey());
                Integer r = sourceArriveSeq.get(right.getKey());
                int lc = l == null ? Integer.MAX_VALUE : l;
                int rc = r == null ? Integer.MAX_VALUE : r;
                return lc != rc ? lc - rc : left.getKey().compareTo(right.getKey());
            }
        });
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

    /** 当前应展示的结果列表：「全部显示」跨源按相关度统一排序，单源则展示该源已排序结果。 */
    private List<Movie.Video> currentDisplayResults() {
        if (selectedSourceKey == null) {
            return MobileSearchHelper.sortSearchResults(results, currentSearchWord, fuzzySearch);
        }
        List<Movie.Video> list = sourceResults.get(selectedSourceKey);
        return list == null ? new ArrayList<Movie.Video>() : list;
    }

    private void refreshDisplayedResults() {
        List<Movie.Video> display = currentDisplayResults();
        resultAdapter.setData(display);
        if (display.isEmpty()) {
            if (pendingCount > 0) {
                showStatus("正在搜索… " + finishedSources.size() + "/" + totalSources + " 个源");
            } else {
                showStatus(fuzzySearch ? "未找到相关内容，可切换搜索源或调整关键词" : "未找到精确匹配，可切换为模糊搜索");
            }
        } else {
            tvStatus.setVisibility(View.GONE);
            rvResults.setVisibility(View.VISIBLE);
        }
    }

    private void updateResultCount() {
        String count = "搜索(" + finishedSources.size() + "/" + totalSources + ")";
        if (tvResultCount != null) {
            tvResultCount.setText(count);
        }
        if (tvStatus != null && tvStatus.getVisibility() == View.VISIBLE
                && results.isEmpty() && pendingCount > 0) {
            tvStatus.setText("正在搜索… " + finishedSources.size() + "/" + totalSources + " 个源");
        }
    }

    private void finishSearch() {
        shutdownSearchTimeout();
        try {
            OkGo.getInstance().cancelTag("search");
        } catch (Throwable ignored) {
        }
        shutdownExecutor();
        // 参考 CatTV：过滤后全局无结果时降级展示各源原始结果，不再用 toast 打断用户，
        // 状态提示内联在结果区，快源结果在搜索过程中即已增量可见。
        if (results.isEmpty() && applyUnfilteredFallback()) {
            rebuildSourceFilter();
        }
        updateResultCount();
        refreshDisplayedResults();
    }

    /** 过滤后全局无结果时，把各源原始结果按相关度排序后降级展示。 */
    private boolean applyUnfilteredFallback() {
        boolean hasRaw = false;
        for (SourceBean bean : sources) {
            List<Movie.Video> raw = rawSourceResults.get(bean.getKey());
            if (raw != null && !raw.isEmpty()) {
                hasRaw = true;
                break;
            }
        }
        if (!hasRaw) return false;
        results.clear();
        sourceResults.clear();
        for (SourceBean bean : sources) {
            List<Movie.Video> raw = rawSourceResults.get(bean.getKey());
            if (raw == null || raw.isEmpty()) continue;
            List<Movie.Video> sorted = MobileSearchHelper.sortSearchResults(raw, currentSearchWord, fuzzySearch);
            results.addAll(sorted);
            sourceResults.put(bean.getKey(), new ArrayList<>(sorted));
        }
        return true;
    }

    private void showStatus(String text) {
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
        // 仅在没有结果时显示居中状态；有结果时由 refreshDisplayedResults 隐藏状态并保持网格可点击
    }

    private void shutdownSearchTimeout() {
        try {
            if (searchTimeoutExecutor != null) {
                searchTimeoutExecutor.shutdownNow();
                searchTimeoutExecutor = null;
            }
        } catch (Throwable ignored) {
        }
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

    /** 取消当前搜索：停止调度线程、线程池与 OkGo 搜索请求。 */
    private void shutdownSearch() {
        shutdownSearchTimeout();
        shutdownExecutor();
        try {
            OkGo.getInstance().cancelTag("search");
        } catch (Throwable ignored) {
        }
        synchronized (pendingSearchKeys) {
            pendingSearchKeys.clear();
        }
        synchronized (waitingSearchTasks) {
            waitingSearchTasks.clear();
        }
        startedSearchKeys.clear();
        releasedSearchKeys.clear();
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
        shutdownSearch();
        try {
            EventBus.getDefault().unregister(this);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
