package com.luoqi.mobile.ui.fragment;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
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
import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.ChipAdapter;
import com.luoqi.mobile.adapter.VideoGridAdapter;
import com.luoqi.mobile.ui.MobileDetailActivity;
import com.luoqi.mobile.ui.MobileSearchActivity;
import com.luoqi.mobile.util.MobileConfig;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端首页：顶部分类 Tab + 3 列影片网格，支持下拉刷新、上拉加载、站点切换与搜索入口。
 */
public class MobileHomeFragment extends Fragment {
    private SourceViewModel sourceViewModel;
    private ChipAdapter sortAdapter;
    private VideoGridAdapter videoAdapter;
    private VideoGridAdapter hotAdapter;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvGrid;
    private RecyclerView rvHot;
    private TextView tvStatus;
    private TextView tvSource;
    private TextView tvLine;
    private TextView tvHotTitle;

    private final List<MovieSort.SortData> sortList = new ArrayList<>();
    private final List<Movie.Video> videoList = new ArrayList<>();
    private MovieSort.SortData currentSort;
    private String homeSourceKey;
    private String loadedApiUrl;
    private int page = 1;
    private int maxPage = 1;
    private boolean loading = false;
    private boolean noMore = false;
    private boolean configWaiting = false;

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
        super.onDestroyView();
    }

    private void initViews(View view) {
        tvSource = view.findViewById(R.id.tv_source);
        tvStatus = view.findViewById(R.id.tv_status);
        rvGrid = view.findViewById(R.id.rv_grid);
        rvHot = view.findViewById(R.id.rv_hot);
        tvLine = view.findViewById(R.id.tv_line);
        tvHotTitle = view.findViewById(R.id.tv_hot_title);
        swipeRefresh = view.findViewById(R.id.swipe_refresh);
        RecyclerView rvSort = view.findViewById(R.id.rv_sort);
        View searchEntry = view.findViewById(R.id.search_entry);
        ImageView ivSearchIcon = view.findViewById(R.id.iv_search_icon);
        ivSearchIcon.setColorFilter(getResources().getColor(R.color.mobile_text_secondary));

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

        searchEntry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(MobileSearchActivity.createIntent(requireContext(), ""));
            }
        });
        tvSource.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSourceDialog();
            }
        });
        View sourceFab = view.findViewById(R.id.iv_source_fab);
        if (sourceFab != null) {
            sourceFab.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showSourceDialog();
                }
            });
        }
    }

    /** 推荐位横向列表。 */
    private void initHotRecycler() {
        if (rvHot == null) return;
        hotAdapter = new VideoGridAdapter();
        rvHot.setLayoutManager(new LinearLayoutManager(getContext(), RecyclerView.HORIZONTAL, false));
        rvHot.setAdapter(hotAdapter);
        hotAdapter.setOnItemClickListener(new VideoGridAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Movie.Video video) {
                openVideo(video);
            }
        });
    }

    /** 根据 HOME_REC 加载推荐位：1 站点推荐 / 2 观看历史 / 0 豆瓣热播(退化为当前站点数据)。 */
    private void loadHotRecommend() {
        if (rvHot == null || hotAdapter == null) return;
        int mode = Hawk.get(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC);
        if (mode == 2) {
            List<VodInfo> records = RoomDataManger.getAllVodRecord(20);
            List<Movie.Video> videos = new ArrayList<>();
            if (records != null) {
                for (VodInfo info : records) {
                    Movie.Video v = new Movie.Video();
                    v.name = info.name;
                    v.id = info.id;
                    v.pic = info.pic;
                    v.sourceKey = info.sourceKey;
                    videos.add(v);
                }
            }
            bindHot(videos, "观看历史");
            return;
        }
        // 站点推荐（1）和豆瓣热播（0）都以当前分类列表作为推荐来源
        if (currentSort != null) {
            bindHot(new ArrayList<Movie.Video>(videoList.subList(0, Math.min(videoList.size(), 20))),
                    mode == 1 ? "站点推荐" : "豆瓣热播");
        }
    }

    private void bindHot(List<Movie.Video> videos, String title) {
        if (videos == null || videos.isEmpty()) {
            rvHot.setVisibility(View.GONE);
            if (tvHotTitle != null) tvHotTitle.setVisibility(View.GONE);
            return;
        }
        hotAdapter.setData(videos);
        rvHot.setVisibility(View.VISIBLE);
        if (tvHotTitle != null) {
            tvHotTitle.setText(title);
            tvHotTitle.setVisibility(View.VISIBLE);
        }
    }

    private void updateLineLabel() {
        if (tvLine == null) return;
        try {
            String line = HistoryHelper.getCurrentConfigAddress();
            tvLine.setText(TextUtils.isEmpty(line) ? "线路" : ("线路 · " + line));
        } catch (Throwable t) {
            tvLine.setText("线路");
        }
    }

    private void observeData() {
        sourceViewModel.sortResult.observe(getViewLifecycleOwner(), new Observer<AbsSortXml>() {
            @Override
            public void onChanged(AbsSortXml absXml) {
                if (absXml == null) return;
                if (homeSourceKey == null || absXml.sourceKey == null || !homeSourceKey.equals(absXml.sourceKey)) return;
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
                if (absXml != null && absXml.movie != null && absXml.movie.videoList != null && !absXml.movie.videoList.isEmpty()) {
                    if (page == 1) {
                        videoList.clear();
                    }
                    videoList.addAll(absXml.movie.videoList);
                    page++;
                    maxPage = absXml.movie.pagecount;
                    noMore = maxPage > 0 && page > maxPage;
                    showContent();
                    videoAdapter.setData(videoList);
                    if (page == 1) loadHotRecommend();
                } else {
                    if (page == 1) {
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
        // 因此切回首页时需要在这里检查接口地址 / 首页数据源是否变化。
        if (!hidden) {
            checkConfigAndReload();
        }
    }

    /** 接口地址、首页数据源或配置就绪状态变化时自动重新加载，无需手动下拉刷新。 */
    private void checkConfigAndReload() {
        if (getView() == null || !isAdded()) return;
        String apiUrl = Hawk.get(HawkConfig.API_URL, "");
        String sourceKey = safeHomeKey();
        boolean apiChanged = loadedApiUrl == null || !loadedApiUrl.equals(apiUrl);
        boolean sourceChanged = homeSourceKey != null && !TextUtils.equals(homeSourceKey, sourceKey);
        boolean waitingConfig = !MobileConfig.isReady() && !MobileConfig.isLoading();
        if (apiChanged || sourceChanged || waitingConfig) {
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

    /** 清空当前首页数据并重新拉取配置与分类，用于接口/数据源/线路切换后自动刷新。 */
    private void reloadFromConfig() {
        if (getView() == null || !isAdded()) return;
        loadedApiUrl = Hawk.get(HawkConfig.API_URL, "");
        homeSourceKey = null;
        configWaiting = false;
        sortList.clear();
        currentSort = null;
        videoList.clear();
        page = 1;
        maxPage = 1;
        noMore = false;
        loading = false;
        if (sortAdapter != null) sortAdapter.setData(new ArrayList<String>());
        if (videoAdapter != null) videoAdapter.setData(videoList);
        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
        ensureConfigAndLoad();
    }

    /** 设置页切换接口 / 线路 / 首页数据源 / 推荐方式后，实时刷新首页。 */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event == null) return;
        if (event.type == RefreshEvent.TYPE_API_URL_CHANGE
                || event.type == RefreshEvent.TYPE_HOME_SOURCE_CHANGE
                || event.type == RefreshEvent.TYPE_REFRESH) {
            reloadFromConfig();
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
        updateLineLabel();
    }

    private void selectSort(int index) {
        if (index < 0 || index >= sortList.size()) return;
        MovieSort.SortData target = sortList.get(index);
        currentSort = target;
        sortAdapter.setSelectedIndex(index);
        page = 1;
        maxPage = 1;
        noMore = false;
        videoList.clear();
        videoAdapter.setData(videoList);
        // 「主页」(my0) 展示推荐位，走历史/站点推荐，不发起普通列表请求
        if (target.id != null && target.id.equals("my0")) {
            loading = false;
            loadHomePage();
            return;
        }
        loading = true;
        showStatus("加载中…");
        sourceViewModel.getList(currentSort, page);
    }

    /** 主页 Tab：用推荐位内容填充网格。 */
    private void loadHomePage() {
        int mode = Hawk.get(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC);
        List<Movie.Video> videos = new ArrayList<>();
        if (mode == 2) {
            List<VodInfo> records = RoomDataManger.getAllVodRecord(40);
            if (records != null) {
                for (VodInfo info : records) {
                    Movie.Video v = new Movie.Video();
                    v.name = info.name; v.id = info.id; v.pic = info.pic; v.sourceKey = info.sourceKey;
                    videos.add(v);
                }
            }
        } else {
            videos.addAll(hotAdapter == null ? new ArrayList<Movie.Video>() : hotAdapter.getData());
        }
        if (videos.isEmpty()) {
            showStatus("暂无推荐内容，可切换到其他分类或下拉刷新");
            return;
        }
        showContent();
        videoList.clear();
        videoList.addAll(videos);
        videoAdapter.setData(videoList);
        noMore = true;
    }

    private void refreshCurrentSort() {
        String apiUrl = Hawk.get(HawkConfig.API_URL, "");
        String sourceKey = safeHomeKey();
        boolean apiChanged = loadedApiUrl == null || !loadedApiUrl.equals(apiUrl);
        boolean sourceChanged = homeSourceKey != null && !TextUtils.equals(homeSourceKey, sourceKey);
        if (apiChanged || sourceChanged || (!MobileConfig.isReady() && !MobileConfig.isLoading())) {
            reloadFromConfig();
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
        if (loading || currentSort == null || noMore) return;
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
        if (video.id != null && video.id.startsWith("msearch:")) {
            startActivity(MobileSearchActivity.createIntent(requireContext(), video.name == null ? "" : video.name));
            return;
        }
        String key = video.sourceKey != null ? video.sourceKey : homeSourceKey;
        startActivity(MobileDetailActivity.createIntent(requireContext(), key, video.id, video.name, video.pic));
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
        videoList.clear();
        page = 1;
        noMore = false;
        loading = false;
        sortAdapter.setData(new ArrayList<String>());
        videoAdapter.setData(videoList);
        homeSourceKey = null;
        loadSort();
    }

    private void showStatus(String text) {
        if (tvStatus == null) return;
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
        rvGrid.setVisibility(View.GONE);
    }

    private void showContent() {
        if (tvStatus == null) return;
        tvStatus.setVisibility(View.GONE);
        rvGrid.setVisibility(View.VISIBLE);
    }
}
