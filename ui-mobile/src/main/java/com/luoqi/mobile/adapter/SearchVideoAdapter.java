package com.luoqi.mobile.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.Movie;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.util.ImgUtil;
import com.luoqi.mobile.R;
import com.luoqi.mobile.util.MobileUi;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端搜索结果适配器，支持两种展示模式：
 * - 缩略图（网格）：竖版圆角海报卡片，2 列；
 * - 文字列表：紧凑横排（小海报 + 片名 + 来源），1 列，参考搜索-文字列表设计稿。
 */
public class SearchVideoAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    public interface OnItemClickListener {
        void onItemClick(Movie.Video video);
    }

    private static final int TYPE_GRID = 0;
    private static final int TYPE_LIST = 1;

    private final List<Movie.Video> data = new ArrayList<>();
    private OnItemClickListener listener;
    private boolean listMode;

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    public void setListMode(boolean listMode) {
        if (this.listMode == listMode) return;
        this.listMode = listMode;
        notifyDataSetChanged();
    }

    public boolean isListMode() {
        return listMode;
    }

    public void setData(List<Movie.Video> list) {
        data.clear();
        if (list != null) data.addAll(list);
        notifyDataSetChanged();
    }

    public List<Movie.Video> getData() {
        return data;
    }

    @Override
    public int getItemViewType(int position) {
        return listMode ? TYPE_LIST : TYPE_GRID;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_LIST) {
            return new ListVH(inflater.inflate(R.layout.item_mobile_search_text, parent, false));
        }
        return new GridVH(inflater.inflate(R.layout.item_mobile_search_video, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, final int position) {
        final Movie.Video video = data.get(position);
        if (video == null) return;
        String sourceName = resolveSourceName(video.sourceKey);
        String note = video.note == null ? "" : video.note.trim();
        String title = video.name == null ? "" : video.name;

        if (holder instanceof ListVH) {
            ListVH vh = (ListVH) holder;
            vh.tvName.setText(title);
            String label;
            if (!TextUtils.isEmpty(sourceName) && !TextUtils.isEmpty(note)) {
                label = sourceName + " | " + note;
            } else if (!TextUtils.isEmpty(sourceName)) {
                label = sourceName;
            } else {
                label = note;
            }
            vh.tvSource.setText(label);
            vh.tvSource.setVisibility(TextUtils.isEmpty(label) ? View.GONE : View.VISIBLE);
            String badgeText = !TextUtils.isEmpty(sourceName) ? sourceName : title;
            if (TextUtils.isEmpty(badgeText)) {
                vh.tvBadge.setVisibility(View.GONE);
            } else {
                vh.tvBadge.setVisibility(View.VISIBLE);
                vh.tvBadge.setText(badgeText.substring(0, 1));
            }
            int radius = MobileUi.dp(vh.itemView.getContext(), 6);
            ImgUtil.load(MobileUi.safeUrl(video.pic), vh.ivPic, radius, 0, 0, title, ImageView.ScaleType.CENTER_CROP);
        } else {
            GridVH vh = (GridVH) holder;
            vh.tvName.setText(title);
            String label;
            if (!TextUtils.isEmpty(sourceName) && !TextUtils.isEmpty(note)) {
                label = sourceName + " " + note;
            } else if (!TextUtils.isEmpty(sourceName)) {
                label = sourceName;
            } else {
                label = note;
            }
            if (TextUtils.isEmpty(label)) {
                vh.tvSource.setVisibility(View.GONE);
            } else {
                vh.tvSource.setVisibility(View.VISIBLE);
                vh.tvSource.setText(label);
            }
            int radius = MobileUi.dp(vh.itemView.getContext(), 8);
            ImgUtil.load(MobileUi.safeUrl(video.pic), vh.ivPic, radius, 0, 0, title, ImageView.ScaleType.CENTER_CROP);
        }
        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onItemClick(video);
            }
        });
    }

    private String resolveSourceName(String sourceKey) {
        try {
            SourceBean bean = ApiConfig.get().getSource(sourceKey);
            if (bean != null && !TextUtils.isEmpty(bean.getName())) {
                return bean.getName();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class GridVH extends RecyclerView.ViewHolder {
        ImageView ivPic;
        TextView tvSource;
        TextView tvName;

        GridVH(@NonNull View itemView) {
            super(itemView);
            ivPic = itemView.findViewById(R.id.iv_pic);
            tvSource = itemView.findViewById(R.id.tv_source);
            tvName = itemView.findViewById(R.id.tv_name);
        }
    }

    static class ListVH extends RecyclerView.ViewHolder {
        ImageView ivPic;
        TextView tvBadge;
        TextView tvSource;
        TextView tvName;

        ListVH(@NonNull View itemView) {
            super(itemView);
            ivPic = itemView.findViewById(R.id.iv_pic);
            tvBadge = itemView.findViewById(R.id.tv_badge);
            tvSource = itemView.findViewById(R.id.tv_source);
            tvName = itemView.findViewById(R.id.tv_name);
        }
    }
}
