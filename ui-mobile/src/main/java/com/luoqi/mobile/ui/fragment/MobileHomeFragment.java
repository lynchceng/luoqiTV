package com.luoqi.mobile.ui.fragment;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.AbsSortXml;
import com.github.tvbox.osc.bean.AbsXml;
import com.github.tvbox.osc.bean.Movie;
import com.github.tvbox.osc.bean.MovieSort;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.util.DefaultConfig;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.UA;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.ChipAdapter;
import com.luoqi.mobile.adapter.VideoGridAdapter;
import com.luoqi.mobile.ui.MobileDetailActivity;
import com.luoqi.mobile.ui.MobileSearchActivity;
import com.luoqi.mobile.util.MobileConfig;
import com.luoqi.mobile.util.MobilePrefs;
import com.luoqi.mobile.util.MobileUi;
import com.lzy.okgo.OkGo;
import com.lzy.okgo.callback.AbsCallback;
import com.lzy.okgo.model.Response;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 手机端首页：顶部分类 Tab + 影片网格，支持下拉刷新、上拉加载、站点切换与搜索入口。
 * 「主页」展示逻辑对齐 TV 端：只展示一类数据——
 * HOME_REC=1 站点推荐（取 AbsSortXml.videoList）、2 观看历史、0/回退 豆瓣热播，
 * 不再同时渲染推荐位与「全部影片」两份数据；其余分类仅展示分类影片列表。
 */
public class MobileHomeFragment extends Fragment {
    private static final String HOME_SORT_ID = "my0";
    private static final String TAG_DOUBAN = "mobile_home_douban";

    private SourceViewModel sourceViewModel;
    private ChipAdapter sortAdapter;
    private VideoGridAdapter videoAdapter;
    private VideoGridAdapter hotAdapter;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvGrid;
    private RecyclerView rvHot;
    private TextView tvStatus;
    private TextView tvSource;
    private TextView tvSectionTitle;
    private ImageView filterFab;

    private final List<MovieSort.SortData> sortList = new ArrayList<>();
    private final List<Movie.Video> videoList = new ArrayList<>();
    private MovieSort.SortData currentSort;
    private AbsSortXml lastSortXml;
    private String homeSourceKey;
    private String loadedApiUrl;
    private int loadedRecMode = -1;
    private int page = 1;
    private int maxPage = 1;
    private boolean loading = false;
    private boolean noMore = false;
    private boolean configWaiting = false;
    private boolean doubanLoading = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mobile_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        sourceViewModel = new ViewModelProvider(this).get(SourceViewModel.class);
        initViews(view);
        observeData();
        if (!EventBus.getDefault().isRegistered(this)) {
            EventBus.getDefault().register(this);
        }
    }

    @Override
    public void onDestroyView() {
        if (EventBus.getDefault().isRegistered(this)) {
            EventBus.getDefault().unregister(this);
        }
        try {
            OkGo.getInstance().cancelTag(TAG_DOUBAN);
        } catch (Throwable ignored) {
        }
        super.onDestroyView();
    }

    private void initViews(View view) {
        tvSource = view.findViewById(R.id.tv_source);
        tvStatus = view.findViewById(R.id.tv_status);
        rvGrid = view.findViewById(R.id.rv_grid);
        rvHot = view.findViewById(R.id.rv_hot);
        tvSectionTitle = view.findViewById(R.id.tv_grid_title);
        swipeRefresh = view.findViewById(R.id.swipe_refresh);
        filterFab = view.findViewById(R.id.iv_source_fab);
        RecyclerView rvSort = view.findViewById(R.id.rv_sort);
        ImageView searchBtn = view.findViewById(R.id.iv_search_btn);
        if (searchBtn != null) {
            searchBtn.setColorFilter(getResources().getColor(R.color.mobile_text_primary));
        }

        initHotRecycler();

        sortAdapter = new ChipAdapter(ChipAdapter.STYLE_TEXT);
        rvSort.setLayoutManager(new LinearLayoutManager(getContext(), RecyclerView.HORIZONTAL, false));
        rvSort.setAdapter(sortAdapter);
        sortAdapter.setOnItemClickListener(new ChipAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                if (position >= 0 && position < sortList.size()) {
                    selectSort(position);
                }
            }
        });

        videoAdapter = new VideoGridAdapter();
        rvGrid.setLayoutManager(new GridLayoutManager(getContext(), 3));
        rvGrid.setAdapter(videoAdapter);
        videoAdapter.setOnItemClickListener(new VideoGridAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Movie.Video video) {
                openVideo(video);
            }
        });
        rvGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy <= 0) return;
                if (isHomeRecPage()) return;
                RecyclerView.LayoutManager manager = recyclerView.getLayoutManager();
                if (!(manager instanceof GridLayoutManager)) return;
                int last = ((GridLayoutManager) manager).findLastVisibleItemPosition();
                if (last >= videoAdapter.getItemCount() - 6) {
                    loadMore();
                }
            }
        });

        swipeRefresh.setColorSchemeResources(R.color.mobile_primary);
        swipeRefresh.setProgressBackgroundColorSchemeResource(R.color.mobile_surface);
        swipeRefresh.setOnRefreshListener(new SwipeRefreshLayout.OnRefreshListener() {
            @Override
            public void onRefresh() {
                refreshCurrentSort();
            }
        });

        if (searchBtn != null) {
            searchBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(MobileSearchActivity.createIntent(requireContext(), ""));
                }
            });
        }
        tvSource.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSourceDialog();
            }
        });
        if (filterFab != null) {
            filterFab.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showFilterDialog();
                }
            });
        }
    }

    /** 推荐横向列表（首页推荐多行显示=否时使用，固定卡片宽度）。 */
    private void initHotRecycler() {
        if (rvHot == null) return;
        hotAdapter = new VideoGridAdapter();
        hotAdapter.setFixedWidthDp(112);
        rvHot.setLayoutManager(new LinearLayoutManager(getContext(), RecyclerView.HORIZONTAL, false));
        rvHot.setAdapter(hotAdapter);
        hotAdapter.setOnItemClickListener(new VideoGridAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Movie.Video video) {
                openVideo(video);
            }
        });
    }

    private boolean isHomeRecPage() {
        return currentSort != null && HOME_SORT_ID.equals(currentSort.id);
    }

    private void observeData() {
        sourceViewModel.sortResult.observe(getViewLifecycleOwner(), new Observer<AbsSortXml>() {
            @Override
            public void onChanged(AbsSortXml absXml) {
                if (absXml == null) return;
                if (homeSourceKey == null || absXml.sourceKey == null || !homeSourceKey.equals(absXml.sourceKey)) return;
                lastSortXml = absXml;
                List<MovieSort.SortData> rawSorts = absXml.classes != null && absXml.classes.sortList != null
                        ? absXml.classes.sortList
                        : new ArrayList<MovieSort.SortData>();
                List<MovieSort.SortData> sorts = DefaultConfig.adjustSort(homeSourceKey, rawSorts, true);
                sortList.clear();
                sortList.addAll(sorts);
                List<String> names = new ArrayList<>();
                for (MovieSort.SortData sortData : sortList) {
                    names.add(sortData.name);
                }
                sortAdapter.setData(names);
                updateSourceLabel();
                swipeRefresh.setRefreshing(false);
                if (!sortList.isEmpty()) {
                    selectSort(0);
                } else {
                    showStatus("暂无分类");
                }
            }
        });

        sourceViewModel.listResult.observe(getViewLifecycleOwner(), new Observer<AbsXml>() {
            @Override
            public void onChanged(AbsXml absXml) {
                loading = false;
                swipeRefresh.setRefreshing(false);
                // 主页推荐模式不请求分类列表，忽略切页后残留的列表回调
                if (isHomeRecPage()) return;
                final boolean firstPage = page == 1;
                if (absXml != null && absXml.movie != null && absXml.movie.videoList != null && !absXml.movie.videoList.isEmpty()) {
                    if (firstPage) {
                        videoList.clear();
                    }
                    videoList.addAll(absXml.movie.videoList);
                    page++;
                    maxPage = absXml.movie.pagecount;
                    noMore = maxPage > 0 && page > maxPage;
                    showContent();
                    videoAdapter.setData(videoList);
                } else {
                    if (firstPage) {
                        videoList.clear();
                        videoAdapter.setData(videoList);
                        showStatus("暂无内容，下拉可重试");
                    } else {
                        noMore = true;
                        MobileUi.toast(getContext(), "没有更多了");
                    }
                }
            }
        });

        sourceViewModel.actionResult.observe(getViewLifecycleOwner(), new Observer<JSONObject>() {
            @Override
            public void onChanged(JSONObject jsonObject) {
                if (jsonObject == null) return;
                String msg = jsonObject.optString("msg", "");
                if (!TextUtils.isEmpty(msg)) {
                    MobileUi.toast(getContext(), msg);
                    refreshCurrentSort();
                }
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        checkConfigAndReload();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        // 底部 Tab 用 hide/show 切换 Fragment，不会触发 onResume，
        // 因此切回首页时需要在这里检查接口地址 / 首页数据源 / 推荐方式是否变化。
        if (!hidden) {
            checkConfigAndReload();
        }
    }

    /** 接口地址、首页数据源、推荐方式或配置就绪状态变化时自动重新加载。 */
    private void checkConfigAndReload() {
        if (getView() == null || !isAdded()) return;
        String apiUrl = MobilePrefs.getString(HawkConfig.API_URL, "");
        String sourceKey = safeHomeKey();
        int recMode = MobilePrefs.getInt(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC);
        boolean apiChanged = loadedApiUrl == null || !loadedApiUrl.equals(apiUrl);
        boolean sourceChanged = homeSourceKey != null && !TextUtils.equals(homeSourceKey, sourceKey);
        boolean recChanged = loadedRecMode != -1 && loadedRecMode != recMode;
        boolean waitingConfig = !MobileConfig.isReady() && !MobileConfig.isLoading();
        if (apiChanged || sourceChanged || recChanged || waitingConfig) {
            reloadFromConfig();
        } else if (MobileConfig.isReady() && sortList.isEmpty() && currentSort == null && !loading) {
            loadSort();
        }
    }

    private String safeHomeKey() {
        try {
            SourceBean home = ApiConfig.get().getHomeSourceBean();
            return home == null ? "" : (home.getKey() == null ? "" : home.getKey());
        } catch (Throwable t) {
            return "";
        }
    }

    /** 清空当前首页数据并重新拉取配置与分类，用于接口/数据源/线路/推荐方式切换后自动刷新。 */
    private void reloadFromConfig() {
        if (getView() == null || !isAdded()) return;
        loadedApiUrl = MobilePrefs.getString(HawkConfig.API_URL, "");
        loadedRecMode = MobilePrefs.getInt(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC);
        homeSourceKey = null;
        lastSortXml = null;
        configWaiting = false;
        doubanLoading = false;
        sortList.clear();
        currentSort = null;
        videoList.clear();
        page = 1;
        maxPage = 1;
        noMore = false;
        loading = false;
        if (sortAdapter != null) sortAdapter.setData(new ArrayList<String>());
        if (videoAdapter != null) videoAdapter.setData(videoList);
        if (hotAdapter != null) hotAdapter.setData(new ArrayList<Movie.Video>());
        if (rvHot != null) rvHot.setVisibility(View.GONE);
        if (tvSectionTitle != null) tvSectionTitle.setVisibility(View.GONE);
        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
        ensureConfigAndLoad();
    }

    /** 设置页切换接口 / 线路 / 首页数据源 / 推荐方式后，实时刷新首页。 */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event == null) return;
        if (event.type == RefreshEvent.TYPE_REFRESH) {
            reloadFromConfig();
        } else if (event.type == RefreshEvent.TYPE_API_URL_CHANGE
                || event.type == RefreshEvent.TYPE_HOME_SOURCE_CHANGE) {
            checkConfigAndReload();
        }
    }

    private void ensureConfigAndLoad() {
        if (configWaiting) return;
        configWaiting = true;
        MobileConfig.ensure(requireActivity(), new MobileConfig.Callback() {
            @Override
            public void onReady(boolean hasConfig) {
                configWaiting = false;
                if (!isAdded() || getView() == null) return;
                if (!hasConfig) {
                    showStatus("请先在「设置」中填写接口地址");
                    return;
                }
                loadSort();
            }
        });
    }

    private void loadSort() {
        SourceBean home = ApiConfig.get().getHomeSourceBean();
        if (home == null || TextUtils.isEmpty(home.getKey())) {
            showStatus(MobileConfig.hasConfig()
                    ? "接口配置加载失败，请检查网络或接口地址后下拉重试"
                    : "请先在「设置」中填写接口地址");
            return;
        }
        homeSourceKey = home.getKey();
        lastSortXml = null;
        sortList.clear();
        currentSort = null;
        sortAdapter.setData(new ArrayList<String>());
        showStatus("正在加载分类…");
        sourceViewModel.getSort(homeSourceKey);
    }

    private void updateSourceLabel() {
        SourceBean home = ApiConfig.get().getHomeSourceBean();
        String name = home == null || home.getName() == null ? "" : home.getName();
        tvSource.setText(TextUtils.isEmpty(name) ? "未设置站点" : name);
    }

    private void selectSort(int index) {
        if (index < 0 || index >= sortList.size()) return;
        MovieSort.SortData target = sortList.get(index);
        currentSort = target;
        sortAdapter.setSelectedIndex(index);
        page = 1;
        maxPage = 1;
        noMore = false;
        loading = false;
        videoList.clear();
        videoAdapter.setData(videoList);
        if (hotAdapter != null) hotAdapter.setData(new ArrayList<Movie.Video>());
        if (rvHot != null) rvHot.setVisibility(View.GONE);
        try {
            OkGo.getInstance().cancelTag(TAG_DOUBAN);
        } catch (Throwable ignored) {
        }
        if (isHomeRecPage()) {
            // 主页：只展示推荐数据（站点推荐 / 观看历史 / 豆瓣热播），与 TV 端一致
            noMore = true;
            if (filterFab != null) filterFab.setVisibility(View.GONE);
            handleHomeRec(false);
            return;
        }
        if (filterFab != null) filterFab.setVisibility(View.VISIBLE);
        if (tvSectionTitle != null) tvSectionTitle.setVisibility(View.GONE);
        loading = true;
        showStatus("加载中…");
        sourceViewModel.getList(currentSort, page);
    }

    /* ---------------- 主页推荐（对齐 TV 端 UserFragment.refreshHomeRec） ---------------- */

    private void handleHomeRec(boolean refresh) {
        if (!isHomeRecPage()) return;
        int mode = MobilePrefs.getInt(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC);
        if (mode == 1) {
            List<Movie.Video> rec = lastSortXml == null ? null : lastSortXml.videoList;
            if (rec != null && !rec.isEmpty()) {
                showRecList(new ArrayList<>(rec), "站点推荐");
                return;
            }
            loadDoubanHot(refresh);
            return;
        }
        if (mode == 2) {
            List<Movie.Video> history = loadHistoryVideos();
            if (!history.isEmpty()) {
                showRecList(history, "观看历史");
                return;
            }
            loadDoubanHot(refresh);
            return;
        }
        loadDoubanHot(refresh);
    }

    private List<Movie.Video> loadHistoryVideos() {
        List<Movie.Video> videos = new ArrayList<>();
        try {
            List<VodInfo> records = RoomDataManger.getAllVodRecord(20);
            if (records != null) {
                for (VodInfo info : records) {
                    if (info == null) continue;
                    Movie.Video v = new Movie.Video();
                    v.id = info.id;
                    v.name = info.name;
                    v.pic = info.pic;
                    v.sourceKey = info.sourceKey;
                    if (!TextUtils.isEmpty(info.playNote)) v.note = "上次看到" + info.playNote;
                    videos.add(v);
                }
            }
        } catch (Throwable ignored) {
        }
        return videos;
    }

    private void showRecList(List<Movie.Video> list, String title) {
        loading = false;
        doubanLoading = false;
        noMore = true;
        page = 1;
        maxPage = 1;
        videoList.clear();
        if (list != null) videoList.addAll(list);
        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
        if (tvSectionTitle != null) {
            tvSectionTitle.setText(title);
            tvSectionTitle.setVisibility(View.VISIBLE);
        }
        if (tvStatus != null) tvStatus.setVisibility(View.GONE);
        boolean multiRow = MobilePrefs.getBool(HawkConfig.HOME_REC_STYLE, HawkConfig.DEFAULT_HOME_REC_STYLE);
        if (multiRow) {
            if (rvHot != null) rvHot.setVisibility(View.GONE);
            if (hotAdapter != null) hotAdapter.setData(new ArrayList<Movie.Video>());
            rvGrid.setVisibility(View.VISIBLE);
            videoAdapter.setData(videoList);
        } else {
            rvGrid.setVisibility(View.GONE);
            videoAdapter.setData(new ArrayList<Movie.Video>());
            if (rvHot != null) rvHot.setVisibility(View.VISIBLE);
            if (hotAdapter != null) hotAdapter.setData(videoList);
        }
    }

    /** 豆瓣热播（对齐 TV 端 setDouBanData / loadHots，带当日缓存）。 */
    private void loadDoubanHot(boolean force) {
        if (tvSectionTitle != null) {
            tvSectionTitle.setText("豆瓣热播");
            tvSectionTitle.setVisibility(View.VISIBLE);
        }
        if (filterFab != null) filterFab.setVisibility(View.GONE);
        if (doubanLoading) return;
        try {
            Calendar cal = Calendar.getInstance();
            final int year = cal.get(Calendar.YEAR);
            final String today = String.format("%d%d%d", year, cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DATE));
            if (!force) {
                String requestDay = Hawk.get("home_hot_day", "");
                if (today.equals(requestDay)) {
                    String json = Hawk.get("home_hot", "");
                    if (!TextUtils.isEmpty(json)) {
                        ArrayList<Movie.Video> cached = parseDouban(json);
                        if (!cached.isEmpty()) {
                            showRecList(cached, "豆瓣热播");
                            return;
                        }
                    }
                }
            }
            doubanLoading = true;
            rvGrid.setVisibility(View.GONE);
            if (rvHot != null) rvHot.setVisibility(View.GONE);
            showStatus("正在加载豆瓣热播…");
            String doubanUrl = "https://movie.douban.com/j/new_search_subjects?sort=U&range=0,10&tags=&playable=1&start=0&year_range=" + year + "," + year;
            OkGo.<String>get(doubanUrl)
                    .tag(TAG_DOUBAN)
                    .headers("User-Agent", UA.randomOne())
                    .execute(new AbsCallback<String>() {
                        @Override
                        public String convertResponse(okhttp3.Response response) throws Throwable {
                            return response.body() == null ? "" : response.body().string();
                        }

                        @Override
                        public void onSuccess(Response<String> response) {
                            final String netJson = response.body();
                            if (TextUtils.isEmpty(netJson)) {
                                postDoubanResult(null, true);
                                return;
                            }
                            Hawk.put("home_hot_day", today);
                            Hawk.put("home_hot", netJson);
                            postDoubanResult(parseDouban(netJson), false);
                        }

                        @Override
                        public void onError(Response<String> response) {
                            super.onError(response);
                            postDoubanResult(null, true);
                        }
                    });
        } catch (Throwable t) {
            doubanLoading = false;
            showStatus("推荐加载失败，下拉可重试");
        }
    }

    private void postDoubanResult(final ArrayList<Movie.Video> list, final boolean failed) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                doubanLoading = false;
                if (!isAdded() || getView() == null) return;
                if (!isHomeRecPage()) return;
                if (failed || list == null || list.isEmpty()) {
                    showStatus("推荐加载失败，下拉可重试");
                    return;
                }
                showRecList(list, "豆瓣热播");
            }
        });
    }

    private ArrayList<Movie.Video> parseDouban(String json) {
        ArrayList<Movie.Video> result = new ArrayList<>();
        try {
            JsonObject infoJson = new Gson().fromJson(json, JsonObject.class);
            JsonArray array = infoJson.getAsJsonArray("data");
            int limit = Math.min(array.size(), 25);
            for (int i = 0; i < limit; i++) {
                JsonObject obj = array.get(i).getAsJsonObject();
                Movie.Video vod = new Movie.Video();
                vod.name = obj.get("title").getAsString();
                String rate = obj.has("rate") && !obj.get("rate").isJsonNull() ? obj.get("rate").getAsString() : "";
                vod.note = rate.isEmpty() ? "" : rate + " 分";
                vod.pic = obj.get("cover").getAsString()
                        + "@User-Agent=" + UA.randomOne()
                        + "@Referer=https://www.douban.com/";
                result.add(vod);
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    private void refreshCurrentSort() {
        String apiUrl = MobilePrefs.getString(HawkConfig.API_URL, "");
        String sourceKey = safeHomeKey();
        int recMode = MobilePrefs.getInt(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC);
        boolean apiChanged = loadedApiUrl == null || !loadedApiUrl.equals(apiUrl);
        boolean sourceChanged = homeSourceKey != null && !TextUtils.equals(homeSourceKey, sourceKey);
        boolean recChanged = loadedRecMode != -1 && loadedRecMode != recMode;
        if (apiChanged || sourceChanged || recChanged || (!MobileConfig.isReady() && !MobileConfig.isLoading())) {
            reloadFromConfig();
            return;
        }
        if (isHomeRecPage()) {
            int mode = MobilePrefs.getInt(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC);
            if (mode == 1) {
                if (!TextUtils.isEmpty(homeSourceKey)) SourceViewModel.clearSortCache(homeSourceKey);
                swipeRefresh.setRefreshing(false);
                loadSort();
            } else {
                doubanLoading = false;
                handleHomeRec(true);
            }
            return;
        }
        if (currentSort == null) {
            swipeRefresh.setRefreshing(false);
            if (homeSourceKey != null) {
                loadSort();
            }
            return;
        }
        page = 1;
        maxPage = 1;
        noMore = false;
        loading = true;
        sourceViewModel.getList(currentSort, page);
    }

    private void loadMore() {
        if (loading || currentSort == null || noMore || isHomeRecPage()) return;
        loading = true;
        sourceViewModel.getList(currentSort, page);
    }

    private void openVideo(Movie.Video video) {
        if (video == null) return;
        if (video.action != null) {
            String key = video.sourceKey != null ? video.sourceKey : homeSourceKey;
            if (!TextUtils.isEmpty(key)) {
                sourceViewModel.action(key, video.action);
            }
            return;
        }
        // 豆瓣热播等没有播放源 id/sourceKey 的卡片：直接跳搜索页，避免进入空详情页（对齐 TV 端）
        if (TextUtils.isEmpty(video.id) || TextUtils.isEmpty(video.sourceKey)) {
            startActivity(MobileSearchActivity.createIntent(requireContext(), video.name == null ? "" : video.name));
            return;
        }
        if (video.id.startsWith("msearch:")) {
            startActivity(MobileSearchActivity.createIntent(requireContext(), video.name == null ? "" : video.name));
            return;
        }
        startActivity(MobileDetailActivity.createIntent(requireContext(), video.sourceKey, video.id, video.name, video.pic));
    }

    private void showSourceDialog() {
        final List<SourceBean> sources = ApiConfig.get().getSwitchSourceBeanList();
        if (sources.isEmpty()) {
            MobileUi.toast(getContext(), "暂无可切换的站点，请先在设置中配置接口");
            return;
        }
        final SourceBean current = ApiConfig.get().getHomeSourceBean();
        int checked = 0;
        for (int i = 0; i < sources.size(); i++) {
            SourceBean bean = sources.get(i);
            if (current != null && current.getKey() != null && current.getKey().equals(bean.getKey())) {
                checked = i;
                break;
            }
        }
        final int checkedIndex = checked;

        View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_mobile_source_grid, null);
        GridView gridView = dialogView.findViewById(R.id.gv_sources);
        gridView.setAdapter(new BaseAdapter() {
            @Override
            public int getCount() {
                return sources.size();
            }

            @Override
            public SourceBean getItem(int position) {
                return sources.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView view;
                if (convertView instanceof TextView) {
                    view = (TextView) convertView;
                } else {
                    view = (TextView) LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.item_mobile_source_grid, parent, false);
                }
                SourceBean bean = sources.get(position);
                String name = bean.getName() == null ? bean.getKey() : bean.getName();
                view.setText(TextUtils.isEmpty(name) ? "未命名站点" : name);
                boolean selected = position == checkedIndex;
                view.setBackgroundResource(selected
                        ? R.drawable.mobile_bg_chip_selected : R.drawable.mobile_bg_card);
                view.setTextColor(ContextCompat.getColor(view.getContext(),
                        selected ? R.color.mobile_white : R.color.mobile_text_primary));
                view.setSelected(selected);
                return view;
            }
        });

        final AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle("切换站点")
                .setView(dialogView)
                .setNegativeButton("取消", null)
                .show();
        gridView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                dialog.dismiss();
                switchSource(sources.get(position));
            }
        });
    }

    private void switchSource(SourceBean target) {
        SourceBean cur = ApiConfig.get().getHomeSourceBean();
        if (cur != null && target.getKey() != null && target.getKey().equals(cur.getKey())) return;
        ApiConfig.get().setSourceBean(target);
        SourceViewModel.clearRuntimeCache();
        sortList.clear();
        currentSort = null;
        lastSortXml = null;
        videoList.clear();
        page = 1;
        noMore = false;
        loading = false;
        sortAdapter.setData(new ArrayList<String>());
        videoAdapter.setData(videoList);
        if (hotAdapter != null) hotAdapter.setData(new ArrayList<Movie.Video>());
        if (rvHot != null) rvHot.setVisibility(View.GONE);
        if (tvSectionTitle != null) tvSectionTitle.setVisibility(View.GONE);
        homeSourceKey = null;
        loadSort();
    }

    /* ---------------- 分类筛选面板（排序 / 地区等） ---------------- */

    /** 右下角悬浮按钮：弹出当前分类的影片筛选面板，而不是切换搜索源。 */
    private void showFilterDialog() {
        if (isHomeRecPage()) return;
        if (currentSort == null) {
            MobileUi.toast(getContext(), "请先选择影片分类");
            return;
        }
        final List<MovieSort.SortFilter> filters = currentSort.filters;
        if (filters == null || filters.isEmpty()) {
            MobileUi.toast(getContext(), "当前分类暂无筛选条件");
            return;
        }
        final Context ctx = requireContext();
        final Map<String, String> pending = new LinkedHashMap<>();
        if (currentSort.filterSelect != null) pending.putAll(currentSort.filterSelect);

        final List<List<TextView>> chipViews = new ArrayList<>();
        final List<List<String>> chipValues = new ArrayList<>();

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color(ctx, R.color.mobile_surface));
        int radius = dp(ctx, 18);
        bg.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        root.setBackground(bg);
        root.setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 12));

        // 标题栏：筛选影片 + 重置
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(ctx);
        title.setText("筛选影片");
        title.setTextColor(color(ctx, R.color.mobile_text_primary));
        title.setTextSize(16);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView reset = new TextView(ctx);
        reset.setText("重置");
        reset.setTextColor(color(ctx, R.color.mobile_primary));
        reset.setTextSize(14);
        reset.setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 4), dp(ctx, 4));
        header.addView(reset);
        root.addView(header);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout groups = new LinearLayout(ctx);
        groups.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(groups);

        for (int i = 0; i < filters.size(); i++) {
            MovieSort.SortFilter filter = filters.get(i);
            TextView groupName = new TextView(ctx);
            groupName.setText(filter.name == null ? "" : filter.name);
            groupName.setTextColor(color(ctx, R.color.mobile_text_primary));
            groupName.setTextSize(14);
            groupName.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            gp.topMargin = dp(ctx, i == 0 ? 10 : 14);
            gp.bottomMargin = dp(ctx, 8);
            groups.addView(groupName, gp);

            HorizontalScrollView hsv = new HorizontalScrollView(ctx);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            hsv.addView(row, new HorizontalScrollView.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            final List<TextView> views = new ArrayList<>();
            final List<String> values = new ArrayList<>();
            if (filter.values != null) {
                for (Map.Entry<String, String> entry : filter.values.entrySet()) {
                    final String display = entry.getKey();
                    final String value = entry.getValue();
                    final TextView chip = new TextView(ctx);
                    chip.setText(display == null ? "" : display);
                    chip.setTextSize(13);
                    chip.setGravity(Gravity.CENTER);
                    chip.setPadding(dp(ctx, 12), dp(ctx, 7), dp(ctx, 12), dp(ctx, 7));
                    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    cp.rightMargin = dp(ctx, 8);
                    row.addView(chip, cp);
                    views.add(chip);
                    values.add(value);
                }
            }
            chipViews.add(views);
            chipValues.add(values);
            groups.addView(hsv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        final Runnable refreshChips = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < filters.size(); i++) {
                    String selected = pending.get(filters.get(i).key);
                    List<TextView> views = chipViews.get(i);
                    List<String> values = chipValues.get(i);
                    for (int j = 0; j < views.size(); j++) {
                        boolean active = selected != null && selected.equals(values.get(j));
                        styleFilterChip(views.get(j), active);
                    }
                }
            }
        };

        for (int i = 0; i < filters.size(); i++) {
            final String key = filters.get(i).key;
            final List<TextView> views = chipViews.get(i);
            final List<String> values = chipValues.get(i);
            for (int j = 0; j < views.size(); j++) {
                final int pos = j;
                views.get(j).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String value = values.get(pos);
                        String cur = pending.get(key);
                        if (cur != null && cur.equals(value)) {
                            pending.remove(key);
                        } else {
                            pending.put(key, value);
                        }
                        refreshChips.run();
                    }
                });
            }
        }
        refreshChips.run();

        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pending.clear();
                refreshChips.run();
            }
        });

        int maxH = (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.56f);
        int scrollH = Math.min(filters.size() * dp(ctx, 88), maxH);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(dp(ctx, 88), scrollH)));

        // 底部按钮：取消 / 确定
        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        actions.setPadding(0, dp(ctx, 10), 0, 0);
        TextView cancel = new TextView(ctx);
        cancel.setText("取消");
        cancel.setTextColor(color(ctx, R.color.mobile_text_secondary));
        cancel.setTextSize(14);
        cancel.setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8));
        actions.addView(cancel);
        TextView ok = new TextView(ctx);
        ok.setText("确定");
        ok.setTextColor(Color.WHITE);
        ok.setTextSize(14);
        ok.setTypeface(null, Typeface.BOLD);
        ok.setPadding(dp(ctx, 22), dp(ctx, 8), dp(ctx, 22), dp(ctx, 8));
        GradientDrawable okBg = new GradientDrawable();
        okBg.setColor(color(ctx, R.color.mobile_primary));
        okBg.setCornerRadius(dp(ctx, 18));
        ok.setBackground(okBg);
        LinearLayout.LayoutParams okp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        okp.leftMargin = dp(ctx, 8);
        actions.addView(ok, okp);
        root.addView(actions);

        final Dialog dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(true);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (currentSort.filterSelect == null) {
                    currentSort.filterSelect = new java.util.HashMap<>();
                }
                currentSort.filterSelect.clear();
                currentSort.filterSelect.putAll(pending);
                dialog.dismiss();
                applyFilterAndReload();
            }
        });
        dialog.show();
        try {
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setGravity(Gravity.BOTTOM);
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.width = WindowManager.LayoutParams.MATCH_PARENT;
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
                window.setAttributes(lp);
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                window.setDimAmount(0.45f);
            }
        } catch (Throwable ignored) {
        }
    }

    private void applyFilterAndReload() {
        if (currentSort == null || isHomeRecPage()) return;
        page = 1;
        maxPage = 1;
        noMore = false;
        loading = true;
        showStatus("加载中…");
        sourceViewModel.getList(currentSort, page);
    }

    private void styleFilterChip(TextView chip, boolean active) {
        Context ctx = chip.getContext();
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(ctx, 16));
        if (active) {
            d.setColor(color(ctx, R.color.mobile_primary));
            chip.setTextColor(Color.WHITE);
            chip.setTypeface(null, Typeface.BOLD);
        } else {
            d.setColor(color(ctx, R.color.mobile_chip_bg));
            chip.setTextColor(color(ctx, R.color.mobile_text_primary));
            chip.setTypeface(null, Typeface.NORMAL);
        }
        chip.setBackground(d);
    }

    private static int color(Context ctx, int resId) {
        return ContextCompat.getColor(ctx, resId);
    }

    private int dp(Context ctx, int value) {
        return MobileUi.dp(ctx, value);
    }

    private void showStatus(String text) {
        if (tvStatus == null) return;
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
        rvGrid.setVisibility(View.GONE);
        if (rvHot != null) rvHot.setVisibility(View.GONE);
    }

    private void showContent() {
        if (tvStatus == null) return;
        tvStatus.setVisibility(View.GONE);
        rvGrid.setVisibility(View.VISIBLE);
        if (rvHot != null) rvHot.setVisibility(View.GONE);
    }
}
