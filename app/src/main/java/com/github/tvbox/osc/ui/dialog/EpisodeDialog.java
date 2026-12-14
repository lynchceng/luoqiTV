package com.github.tvbox.osc.ui.dialog;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.chad.library.adapter.base.BaseQuickAdapter;
import com.chad.library.adapter.base.BaseViewHolder;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.util.FastClickCheckUtil;
import com.owen.tvrecyclerview.widget.TvRecyclerView;
import com.owen.tvrecyclerview.widget.V7GridLayoutManager;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

public class EpisodeDialog extends BaseDialog {
    public interface EpisodeSelectListener {
        void selectEpisode(int position);
    }

    private final List<VodInfo.VodSeries> episodes;
    private final int selectedPosition;
    private final EpisodeSelectListener listener;

    public EpisodeDialog(@NonNull @NotNull Context context, List<VodInfo.VodSeries> episodes, int selectedPosition, EpisodeSelectListener listener) {
        super(context);
        if (context instanceof Activity) setOwnerActivity((Activity) context);
        this.episodes = episodes == null ? new ArrayList<>() : new ArrayList<>(episodes);
        this.selectedPosition = Math.max(0, Math.min(selectedPosition, Math.max(0, this.episodes.size() - 1)));
        this.listener = listener;
        setContentView(R.layout.dialog_episode);
        init();
    }

    private void init() {
        findViewById(R.id.episode_dismiss).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                dismiss();
            }
        });

        TvRecyclerView episodeList = findViewById(R.id.episode_list);
        EpisodeAdapter adapter = new EpisodeAdapter(selectedPosition);
        episodeList.setHasFixedSize(true);
        V7GridLayoutManager layoutManager = new V7GridLayoutManager(getContext(), 1);
        episodeList.setLayoutManager(layoutManager);
        episodeList.setAdapter(adapter);
        adapter.setNewData(episodes);
        int initialGridWidth = getContext().getResources().getDisplayMetrics().widthPixels
                - getContext().getResources().getDimensionPixelSize(R.dimen.vs_100) * 2
                - getContext().getResources().getDimensionPixelSize(R.dimen.vs_20) * 2;
        if (initialGridWidth > 0) {
            layoutManager.setSpanCount(getSpanCount(initialGridWidth));
            adjustListHeight(episodeList, layoutManager);
            scrollToSelectedPosition(layoutManager);
            episodeList.setSelectedPosition(selectedPosition);
        }
        adapter.setOnItemClickListener(new BaseQuickAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(BaseQuickAdapter adapter, View view, int position) {
                FastClickCheckUtil.check(view);
                dismiss();
                if (listener != null) listener.selectEpisode(position);
            }
        });
        episodeList.post(new Runnable() {
            @Override
            public void run() {
                if (episodeList.getWidth() <= 0) {
                    episodeList.postDelayed(this, 50);
                    return;
                }
                int spanCount = getSpanCount(episodeList.getWidth());
                if (layoutManager.getSpanCount() != spanCount) {
                    layoutManager.setSpanCount(spanCount);
                    scrollToSelectedPosition(layoutManager);
                }
                // 行数变化后重新按实际行数贴合高度(最多 5 行), 避免少量剧集时大片空白
                adjustListHeight(episodeList, layoutManager);
                episodeList.setSelectedPosition(selectedPosition);
                requestSelectedEpisodeFocus(episodeList, layoutManager, 0);
            }
        });
    }

    /**
     * 按实际集数贴合弹窗高度: 最多显示 5 行, 集数少时按真实行数收缩, 避免大片空白。
     * 每行高度 = 项内容(vs_40) + 上下 margin(vs_5 × 2)。
     */
    private void adjustListHeight(TvRecyclerView episodeList, V7GridLayoutManager layoutManager) {
        if (episodes.isEmpty()) return;
        int spanCount = Math.max(1, layoutManager.getSpanCount());
        int rows = (episodes.size() + spanCount - 1) / spanCount;
        rows = Math.max(1, Math.min(5, rows));
        int rowHeight = getContext().getResources().getDimensionPixelSize(R.dimen.vs_40)
                + getContext().getResources().getDimensionPixelSize(R.dimen.vs_5) * 2;
        int height = rows * rowHeight;
        ViewGroup.LayoutParams lp = episodeList.getLayoutParams();
        if (lp != null && lp.height != height) {
            lp.height = height;
            episodeList.setLayoutParams(lp);
        }
    }

    private void scrollToSelectedPosition(V7GridLayoutManager layoutManager) {
        // 当前集上方预留两排，避免贴在顶部时遥控上键找不到可移动的焦点项。
        int rowsBeforeSelected = 2;
        int startPosition = Math.max(0, selectedPosition - layoutManager.getSpanCount() * rowsBeforeSelected);
        layoutManager.scrollToPositionWithOffset(startPosition, 0);
    }

    private void requestSelectedEpisodeFocus(final TvRecyclerView episodeList,
                                             final V7GridLayoutManager layoutManager,
                                             final int retryCount) {
        episodeList.postDelayed(new Runnable() {
            @Override
            public void run() {
                View selectedView = layoutManager.findViewByPosition(selectedPosition);
                if (selectedView != null) {
                    selectedView.requestFocus();
                } else if (retryCount < 3) {
                    scrollToSelectedPosition(layoutManager);
                    requestSelectedEpisodeFocus(episodeList, layoutManager, retryCount + 1);
                }
            }
        }, 50);
    }

    private int getSpanCount(int gridWidth) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(getContext().getResources().getDimension(R.dimen.ts_18));
        Rect bounds = new Rect();
        int maxTextWidth = 1;
        for (VodInfo.VodSeries episode : episodes) {
            String name = episode == null || episode.name == null ? "" : episode.name;
            paint.getTextBounds(name, 0, name.length(), bounds);
            maxTextWidth = Math.max(maxTextWidth, bounds.width());
        }
        int itemPadding = getContext().getResources().getDimensionPixelSize(R.dimen.vs_6) * 2;
        int itemSpacing = getContext().getResources().getDimensionPixelSize(R.dimen.vs_12);
        int itemWidth = maxTextWidth + itemPadding + itemSpacing;
        // 每行至少 6 集，最多 8 集；长集名按实测宽度自动减少列数
        return Math.max(6, Math.min(8, gridWidth / Math.max(1, itemWidth)));
    }

    @Override
    public void show() {
        super.show();
        if (!isShowing()) return;
        Window window = getWindow();
        if (window != null) {
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
    }

    private static class EpisodeAdapter extends BaseQuickAdapter<VodInfo.VodSeries, BaseViewHolder> {
        private final int selectedPosition;

        EpisodeAdapter(int selectedPosition) {
            super(R.layout.item_episode_grid, new ArrayList<VodInfo.VodSeries>());
            this.selectedPosition = selectedPosition;
        }

        @Override
        protected void convert(BaseViewHolder helper, VodInfo.VodSeries item) {
            TextView series = helper.getView(R.id.tvSeries);
            series.setText(item == null ? "" : item.name);
            series.setTextColor(helper.getLayoutPosition() == selectedPosition
                    ? mContext.getResources().getColor(R.color.color_02F8E1)
                    : Color.WHITE);
        }
    }
}
