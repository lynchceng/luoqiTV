package com.luoqi.mobile.adapter;

import android.graphics.drawable.GradientDrawable;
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
 * 详情页「快搜」结果列表：方形圆角海报 + 片名 + 集数/状态 + 来源图标与来源名。
 */
public class QuickSearchAdapter extends RecyclerView.Adapter<QuickSearchAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(Movie.Video video);
    }

    private static final int[] ICON_COLORS = {
            0xFFE57373, 0xFFF06292, 0xFFBA68C8, 0xFF9575CD, 0xFF7986CB,
            0xFF64B5F6, 0xFF4DB6AC, 0xFF81C784, 0xFFFFB74D, 0xFFA1887F
    };

    private final List<Movie.Video> data = new ArrayList<>();
    private OnItemClickListener listener;

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    public void setData(List<Movie.Video> list) {
        data.clear();
        if (list != null) data.addAll(list);
        notifyDataSetChanged();
    }

    public void addData(List<Movie.Video> list) {
        if (list == null || list.isEmpty()) return;
        int start = data.size();
        data.addAll(list);
        notifyItemRangeInserted(start, list.size());
    }

    public void clear() {
        data.clear();
        notifyDataSetChanged();
    }

    public int size() {
        return data.size();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mobile_quick_search, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, final int position) {
        final Movie.Video video = data.get(position);
        if (video == null) return;
        holder.tvTitle.setText(video.name == null ? "" : video.name);
        String note = video.note == null ? "" : video.note.trim();
        if (TextUtils.isEmpty(note)) {
            holder.tvNote.setVisibility(View.GONE);
        } else {
            holder.tvNote.setVisibility(View.VISIBLE);
            holder.tvNote.setText(note);
        }

        String sourceName = "";
        String typeLabel = "";
        try {
            SourceBean bean = ApiConfig.get().getSource(video.sourceKey);
            if (bean != null) {
                sourceName = bean.getName() == null ? bean.getKey() : bean.getName();
                typeLabel = typeLabel(bean.getType());
            }
        } catch (Throwable ignored) {
        }
        if (TextUtils.isEmpty(sourceName)) sourceName = video.sourceKey == null ? "" : video.sourceKey;
        String label = TextUtils.isEmpty(typeLabel) ? sourceName : (sourceName + " | " + typeLabel);
        holder.tvSourceName.setText(label);

        String first = sourceName.trim().isEmpty() ? "?" : sourceName.trim().substring(0, 1);
        holder.tvSourceIcon.setText(first);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        int hash = sourceName == null ? 0 : Math.abs(sourceName.hashCode());
        bg.setColor(ICON_COLORS[hash % ICON_COLORS.length]);
        holder.tvSourceIcon.setBackgroundDrawable(bg);

        int radius = MobileUi.dp(holder.itemView.getContext(), 8);
        ImgUtil.load(MobileUi.safeUrl(video.pic), holder.ivPoster, radius, 0, 0,
                video.name == null ? "" : video.name, ImageView.ScaleType.CENTER_CROP);
        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onItemClick(video);
            }
        });
    }

    private String typeLabel(int type) {
        switch (type) {
            case 0:
                return "XML";
            case 1:
                return "JSON";
            case 3:
                return "APP";
            case 4:
                return "JSON";
            default:
                return "";
        }
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        ImageView ivPoster;
        TextView tvTitle;
        TextView tvNote;
        TextView tvSourceIcon;
        TextView tvSourceName;

        VH(@NonNull View itemView) {
            super(itemView);
            ivPoster = itemView.findViewById(R.id.iv_poster);
            tvTitle = itemView.findViewById(R.id.tv_title);
            tvNote = itemView.findViewById(R.id.tv_note);
            tvSourceIcon = itemView.findViewById(R.id.tv_source_icon);
            tvSourceName = itemView.findViewById(R.id.tv_source_name);
        }
    }
}
