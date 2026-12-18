package com.github.tvbox.osc.ui.adapter;

import android.text.TextUtils;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.chad.library.adapter.base.BaseQuickAdapter;
import com.chad.library.adapter.base.BaseViewHolder;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.CacheManager;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.ImgUtil;
import com.github.tvbox.osc.util.MD5;

import java.util.ArrayList;
import java.util.List;

import me.jessyan.autosize.utils.AutoSizeUtils;

public class HistoryAdapter extends BaseQuickAdapter<VodInfo, BaseViewHolder> {
    public HistoryAdapter() {
        super(R.layout.item_grid, new ArrayList<>());
    }

    @Override
    protected void convert(BaseViewHolder helper, VodInfo item) {
        FrameLayout tvDel = helper.getView(R.id.delFrameLayout);
        tvDel.setVisibility(HawkConfig.hotVodDelete ? View.VISIBLE : View.GONE);

        TextView tvYear = helper.getView(R.id.tvYear);
        SourceBean bean = ApiConfig.get().getSource(item.sourceKey);
        tvYear.setText(bean != null ? bean.getName() : "搜");
        helper.setVisible(R.id.tvLang, false);
        helper.setVisible(R.id.tvArea, false);
        if (item.note == null || item.note.isEmpty()) {
            helper.setVisible(R.id.tvNote, false);
        } else {
            helper.setText(R.id.tvNote, item.note);
        }
        helper.setText(R.id.tvName, item.name);
        ImageView ivThumb = helper.getView(R.id.ivThumb);
        if (!TextUtils.isEmpty(item.pic)) {
            ImgUtil.load(item.pic, ivThumb, AutoSizeUtils.mm2px(mContext, 10), AutoSizeUtils.mm2px(mContext, ImgUtil.defaultWidth), AutoSizeUtils.mm2px(mContext, ImgUtil.defaultHeight), item.name);
        } else {
            ivThumb.setImageDrawable(ImgUtil.createTextDrawable(item.name));
        }

        TextView tvProgressBar = helper.getView(R.id.tvProgressBar);
        String url = null;
        try {
            if (item.seriesMap != null && !TextUtils.isEmpty(item.playFlag)) {
                List<VodInfo.VodSeries> seriesList = item.seriesMap.get(item.playFlag);
                if (seriesList != null && item.playIndex >= 0 && item.playIndex < seriesList.size()) {
                    VodInfo.VodSeries series = seriesList.get(item.playIndex);
                    if (series != null) url = series.url;
                }
            }
        } catch (Exception ignore) {
        }
        if (!TextUtils.isEmpty(url)) {
            Object cache = CacheManager.getCache(MD5.string2MD5(url));
            if (cache instanceof Long && (Long) cache > 0) {
                long minutes = (Long) cache / 60000L;
                tvProgressBar.setText(minutes >= 1 ? "已看 " + minutes + " 分钟" : "已看不足 1 分钟");
                tvProgressBar.setVisibility(View.VISIBLE);
            } else {
                tvProgressBar.setVisibility(View.GONE);
            }
        } else {
            tvProgressBar.setVisibility(View.GONE);
        }
    }
}