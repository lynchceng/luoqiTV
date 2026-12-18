package com.luoqi.mobile.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.bean.AbsXml;
import com.github.tvbox.osc.bean.Movie;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.util.ImgUtil;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.ChipAdapter;
import com.luoqi.mobile.adapter.SeriesAdapter;
import com.luoqi.mobile.util.MobileConfig;
import com.luoqi.mobile.util.MobileUi;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端影片详情页：海报、基本信息、收藏、线路与选集，点击剧集进入播放页。
 */
public class MobileDetailActivity extends BaseMobileActivity {
    private static final String EXTRA_SOURCE_KEY = "source_key";
    private static final String EXTRA_ID = "id";
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_PIC = "pic";

    private ImageView ivPic;
    private TextView tvTitle;
    private TextView tvName;
    private TextView tvInfo;
    private TextView tvActor;
    private TextView tvDirector;
    private TextView tvSource;
    private TextView tvDes;
    private TextView tvPlay;
    private TextView tvCollect;
    private TextView tvSeriesTitle;
    private TextView tvStatus;
    private View scrollContent;
    private RecyclerView rvFlags;
    private RecyclerView rvSeries;

    private SourceViewModel sourceViewModel;
    private ChipAdapter flagAdapter;
    private SeriesAdapter seriesAdapter;

    private String sourceKey;
    private String vodId;
    private String vodName;
    private String vodPic;
    private Movie.Video mVideo;
    private VodInfo vodInfo;
    private boolean desExpanded = false;
    private boolean loaded = false;

    public static Intent createIntent(Context context, String sourceKey, String id, String title, String pic) {
        Intent intent = new Intent(context, MobileDetailActivity.class);
        intent.putExtra(EXTRA_SOURCE_KEY, sourceKey == null ? "" : sourceKey);
        intent.putExtra(EXTRA_ID, id == null ? "" : id);
        intent.putExtra(EXTRA_TITLE, title == null ? "" : title);
        intent.putExtra(EXTRA_PIC, pic == null ? "" : pic);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mobile_detail);
        Intent intent = getIntent();
        sourceKey = intent == null ? "" : safe(intent.getStringExtra(EXTRA_SOURCE_KEY));
        vodId = intent == null ? "" : safe(intent.getStringExtra(EXTRA_ID));
        vodName = intent == null ? "" : safe(intent.getStringExtra(EXTRA_TITLE));
        vodPic = intent == null ? "" : safe(intent.getStringExtra(EXTRA_PIC));
        initViews();
        sourceViewModel = new ViewModelProvider(this).get(SourceViewModel.class);
        observeDetail();
        loadDetail();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private void initViews() {
        ivPic = findViewById(R.id.iv_pic);
        tvTitle = findViewById(R.id.tv_title);
        tvName = findViewById(R.id.tv_name);
        tvInfo = findViewById(R.id.tv_info);
        tvActor = findViewById(R.id.tv_actor);
        tvDirector = findViewById(R.id.tv_director);
        tvSource = findViewById(R.id.tv_source);
        tvDes = findViewById(R.id.tv_des);
        tvPlay = findViewById(R.id.tv_play);
        tvCollect = findViewById(R.id.tv_collect);
        tvSeriesTitle = findViewById(R.id.tv_series_title);
        tvStatus = findViewById(R.id.tv_status);
        scrollContent = findViewById(R.id.scroll_content);
        rvFlags = findViewById(R.id.rv_flags);
        rvSeries = findViewById(R.id.rv_series);

        tvTitle.setText(TextUtils.isEmpty(vodName) ? "影片详情" : vodName);

        findViewById(R.id.iv_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        flagAdapter = new ChipAdapter(ChipAdapter.STYLE_CHIP);
        rvFlags.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        rvFlags.setAdapter(flagAdapter);
        flagAdapter.setOnItemClickListener(new ChipAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                switchFlag(position);
            }
        });

        seriesAdapter = new SeriesAdapter(true);
        rvSeries.setLayoutManager(new GridLayoutManager(this, 4));
        rvSeries.setAdapter(seriesAdapter);
        seriesAdapter.setOnItemClickListener(new SeriesAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                selectSeries(position);
            }
        });

        tvPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                playCurrent();
            }
        });
        tvCollect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleCollect();
            }
        });
        View tvQuickSearch = findViewById(R.id.tv_quick_search);
        if (tvQuickSearch != null) tvQuickSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String wd = TextUtils.isEmpty(vodName) ? (mVideo == null ? "" : mVideo.name) : vodName;
                startActivity(MobileSearchActivity.createIntent(MobileDetailActivity.this, wd));
            }
        });
        View tvChangeSource = findViewById(R.id.tv_change_source);
        if (tvChangeSource != null) tvChangeSource.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String wd = TextUtils.isEmpty(vodName) ? (mVideo == null ? "" : mVideo.name) : vodName;
                if (TextUtils.isEmpty(wd)) {
                    MobileUi.toast(MobileDetailActivity.this, "暂无片名，无法换源");
                    return;
                }
                startActivity(MobileSearchActivity.createIntent(MobileDetailActivity.this, wd));
            }
        });
        View tvReverse = findViewById(R.id.tv_reverse);
        if (tvReverse != null) tvReverse.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleReverse();
            }
        });
        View tvCopyUrl = findViewById(R.id.tv_copy_url);
        if (tvCopyUrl != null) tvCopyUrl.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyCurrentUrl();
            }
        });
        tvDes.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                desExpanded = !desExpanded;
                tvDes.setMaxLines(desExpanded ? 30 : 3);
                tvDes.setEllipsize(desExpanded ? null : TextUtils.TruncateAt.END);
            }
        });
    }

    private void loadDetail() {
        if (TextUtils.isEmpty(vodId) || vodId.startsWith("msearch:")) {
            showStatus("无法打开该影片，请返回重试");
            return;
        }
        showStatus("加载中…");
        MobileConfig.ensure(this, new MobileConfig.Callback() {
            @Override
            public void onReady(boolean hasConfig) {
                if (isFinishing() || loaded) return;
                if (!hasConfig) {
                    showStatus("请先在「设置」中填写接口地址");
                    return;
                }
                if (ApiConfig.get().getSource(sourceKey) == null) {
                    showStatus("无法打开该影片，请返回重试");
                    return;
                }
                sourceViewModel.getDetail(sourceKey, vodId, false);
            }
        });
    }

    private void observeDetail() {
        sourceViewModel.detailResult.observe(this, new Observer<AbsXml>() {
            @Override
            public void onChanged(AbsXml absXml) {
                if (absXml != null && !TextUtils.isEmpty(absXml.sourceKey)
                        && !absXml.sourceKey.equals(sourceKey)
                        && !"push_fallback".equals(absXml.sourceKey)) {
                    return;
                }
                if (absXml != null && absXml.movie != null && absXml.movie.videoList != null && !absXml.movie.videoList.isEmpty()) {
                    mVideo = absXml.movie.videoList.get(0);
                    mVideo.id = vodId;
                    if (TextUtils.isEmpty(mVideo.name)) mVideo.name = vodName;
                    if ((mVideo.pic == null || mVideo.pic.isEmpty()) && !TextUtils.isEmpty(vodPic)) {
                        mVideo.pic = vodPic;
                    }
                    vodInfo = new VodInfo();
                    vodInfo.setVideo(mVideo);
                    vodInfo.sourceKey = TextUtils.isEmpty(mVideo.sourceKey) ? sourceKey : mVideo.sourceKey;
                    sourceKey = vodInfo.sourceKey;
                    loaded = true;
                    bindDetail();
                } else {
                    showStatus("加载失败，请返回重试");
                }
            }
        });
    }

    private void bindDetail() {
        tvName.setText(mVideo.name == null ? "" : mVideo.name);
        tvTitle.setText(TextUtils.isEmpty(mVideo.name) ? "影片详情" : mVideo.name);
        StringBuilder info = new StringBuilder();
        if (mVideo.year > 0) info.append(mVideo.year).append("  ");
        if (!TextUtils.isEmpty(mVideo.area)) info.append(mVideo.area).append("  ");
        if (!TextUtils.isEmpty(mVideo.type)) info.append(mVideo.type).append("  ");
        if (!TextUtils.isEmpty(mVideo.lang)) info.append(mVideo.lang);
        tvInfo.setText(info.toString().trim());
        tvActor.setText(TextUtils.isEmpty(mVideo.actor) ? "" : ("演员：" + MobileUi.stripHtml(mVideo.actor)));
        tvDirector.setText(TextUtils.isEmpty(mVideo.director) ? "" : ("导演：" + MobileUi.stripHtml(mVideo.director)));
        tvDes.setText(MobileUi.stripHtml(mVideo.des));
        SourceBean bean = ApiConfig.get().getSource(sourceKey);
        tvSource.setText("来源：" + (bean == null || TextUtils.isEmpty(bean.getName()) ? sourceKey : bean.getName()));
        ImgUtil.load(MobileUi.safeUrl(mVideo.pic), ivPic, 0, 0, 0, mVideo.name, ImageView.ScaleType.CENTER_CROP);
        updateCollectText();

        if (vodInfo.seriesMap == null || vodInfo.seriesMap.isEmpty()) {
            tvPlay.setVisibility(View.GONE);
            rvFlags.setVisibility(View.GONE);
            rvSeries.setVisibility(View.GONE);
            tvSeriesTitle.setVisibility(View.GONE);
            showContent();
            MobileUi.toast(this, "该影片暂无可播放地址");
            return;
        }
        tvPlay.setVisibility(View.VISIBLE);
        rvFlags.setVisibility(View.VISIBLE);
        rvSeries.setVisibility(View.VISIBLE);
        tvSeriesTitle.setVisibility(View.VISIBLE);

        VodInfo record = RoomDataManger.getVodInfo(sourceKey, vodId);
        if (record != null) {
            vodInfo.playIndex = Math.max(record.playIndex, 0);
            vodInfo.playFlag = record.playFlag;
            vodInfo.playerCfg = record.playerCfg == null ? "" : record.playerCfg;
            vodInfo.reverseSort = record.reverseSort;
        }
        if (vodInfo.reverseSort) {
            vodInfo.reverse();
        }
        if (TextUtils.isEmpty(vodInfo.playFlag) || !vodInfo.seriesMap.containsKey(vodInfo.playFlag)) {
            vodInfo.playFlag = String.valueOf(vodInfo.seriesMap.keySet().toArray()[0]);
        }
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || series.isEmpty()) {
            tvPlay.setVisibility(View.GONE);
            rvSeries.setVisibility(View.GONE);
            showContent();
            MobileUi.toast(this, "该影片暂无可播放地址");
            return;
        }
        vodInfo.playIndex = Math.max(0, Math.min(vodInfo.playIndex, series.size() - 1));
        refreshFlags();
        refreshSeries();
        showContent();
    }

    private void refreshFlags() {
        if (vodInfo == null || vodInfo.seriesFlags == null) return;
        List<String> names = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < vodInfo.seriesFlags.size(); i++) {
            VodInfo.VodSeriesFlag flag = vodInfo.seriesFlags.get(i);
            names.add(flag.name);
            boolean sel = flag.name != null && flag.name.equals(vodInfo.playFlag);
            flag.selected = sel;
            if (sel) selected = i;
        }
        flagAdapter.setData(names);
        flagAdapter.setSelectedIndex(selected);
    }

    private void refreshSeries() {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null) series = new ArrayList<>();
        for (int i = 0; i < series.size(); i++) {
            series.get(i).selected = i == vodInfo.playIndex;
        }
        seriesAdapter.setData(series, vodInfo.playIndex);
        tvSeriesTitle.setText("选集（共 " + series.size() + " 集）");
        TextView tvPlayUrl = findViewById(R.id.tv_play_url);
        if (tvPlayUrl != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < series.size()) {
            String url = series.get(vodInfo.playIndex).url;
            tvPlayUrl.setText(TextUtils.isEmpty(url) ? "" : ("播放地址：" + url));
            tvPlayUrl.setVisibility(TextUtils.isEmpty(url) ? View.GONE : View.VISIBLE);
        }
    }

    /** 正序 / 倒序切换。 */
    private void toggleReverse() {
        if (vodInfo == null || vodInfo.seriesMap == null || vodInfo.seriesMap.isEmpty()) return;
        vodInfo.reverseSort = !vodInfo.reverseSort;
        vodInfo.reverse();
        refreshFlags();
        refreshSeries();
        MobileUi.toast(this, vodInfo.reverseSort ? "已切换为倒序" : "已切换为正序");
    }

    /** 复制当前剧集的播放地址。 */
    private void copyCurrentUrl() {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || vodInfo.playIndex < 0 || vodInfo.playIndex >= series.size()) return;
        String url = series.get(vodInfo.playIndex).url;
        if (TextUtils.isEmpty(url)) {
            MobileUi.toast(this, "当前剧集无播放地址");
            return;
        }
        MobileUi.copyToClipboard(this, MobileUi.safeUrl(url));
        MobileUi.toast(this, "播放地址已复制");
    }

    private void switchFlag(int position) {
        if (vodInfo == null || vodInfo.seriesFlags == null || position < 0 || position >= vodInfo.seriesFlags.size()) return;
        String newFlag = vodInfo.seriesFlags.get(position).name;
        if (newFlag == null || newFlag.equals(vodInfo.playFlag)) return;
        String oldEpisodeName = null;
        List<VodInfo.VodSeries> oldList = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (oldList != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < oldList.size()) {
            oldEpisodeName = oldList.get(vodInfo.playIndex).name;
        }
        vodInfo.playFlag = newFlag;
        List<VodInfo.VodSeries> newList = vodInfo.seriesMap.get(newFlag);
        int newIndex = 0;
        if (newList != null && oldEpisodeName != null) {
            for (int i = 0; i < newList.size(); i++) {
                if (oldEpisodeName.equals(newList.get(i).name)) {
                    newIndex = i;
                    break;
                }
            }
        }
        vodInfo.playIndex = newIndex;
        refreshFlags();
        refreshSeries();
    }

    private void selectSeries(int position) {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || position < 0 || position >= series.size()) return;
        vodInfo.playIndex = position;
        refreshSeries();
        playCurrent();
    }

    private void playCurrent() {
        if (vodInfo == null || vodInfo.seriesMap == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || series.isEmpty() || vodInfo.playIndex < 0 || vodInfo.playIndex >= series.size()) return;
        vodInfo.playNote = series.get(vodInfo.playIndex).name;
        App.getInstance().setVodInfo(vodInfo);
        RoomDataManger.insertVodRecord(sourceKey, vodInfo);
        startActivity(MobilePlayActivity.createIntent(this));
    }

    private void toggleCollect() {
        if (vodInfo == null) return;
        if (RoomDataManger.isVodCollect(sourceKey, vodId)) {
            RoomDataManger.deleteVodCollect(sourceKey, vodInfo);
            MobileUi.toast(this, "已取消收藏");
        } else {
            RoomDataManger.insertVodCollect(sourceKey, vodInfo);
            MobileUi.toast(this, "已加入收藏");
        }
        updateCollectText();
    }

    private void updateCollectText() {
        boolean collect = RoomDataManger.isVodCollect(sourceKey, vodId);
        tvCollect.setText(collect ? "已收藏" : "收藏");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (vodInfo != null && vodInfo.seriesMap != null && !vodInfo.seriesMap.isEmpty()) {
            VodInfo record = RoomDataManger.getVodInfo(sourceKey, vodId);
            if (record != null && !TextUtils.isEmpty(record.playFlag) && vodInfo.seriesMap.containsKey(record.playFlag)) {
                vodInfo.playFlag = record.playFlag;
                List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
                if (series != null && !series.isEmpty()) {
                    vodInfo.playIndex = Math.max(0, Math.min(record.playIndex, series.size() - 1));
                    refreshFlags();
                    refreshSeries();
                }
            }
            updateCollectText();
        }
    }

    private void showStatus(String text) {
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
        if (scrollContent != null) scrollContent.setVisibility(View.GONE);
    }

    private void showContent() {
        tvStatus.setVisibility(View.GONE);
        if (scrollContent != null) scrollContent.setVisibility(View.VISIBLE);
    }
}
