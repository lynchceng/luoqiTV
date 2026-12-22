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
 * 手机端搜索结果海报卡片（参考影视类 App 搜索页）：
 * 竖版圆角海报 + 左上角「源名/更新集数」标签 + 底部渐变遮罩上的片名。
 */
public class SearchVideoAdapter extends RecyclerView.Adapter<SearchVideoAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(Movie.Video video);
    }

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

    public List<Movie.Video> getData() {
        return data;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mobile_search_video, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, final int position) {
        final Movie.Video video = data.get(position);
        if (video == null) return;
        holder.tvName.setText(video.name == null ? "" : video.name);

        String sourceName = "";
        try {
            SourceBean bean = ApiConfig.get().getSource(video.sourceKey);
            if (bean != null && !TextUtils.isEmpty(bean.getName())) {
                sourceName = bean.getName();
            }
        } catch (Throwable ignored) {
        }
        String note = video.note == null ? "" : video.note.trim();
        String label;
        if (!TextUtils.isEmpty(sourceName) && !TextUtils.isEmpty(note)) {
            label = sourceName + " " + note;
        } else if (!TextUtils.isEmpty(sourceName)) {
            label = sourceName;
        } else {
            label = note;
        }
        if (TextUtils.isEmpty(label)) {
            holder.tvSource.setVisibility(View.GONE);
        } else {
            holder.tvSource.setVisibility(View.VISIBLE);
            holder.tvSource.setText(label);
        }

        String title = video.name == null ? "" : video.name;
        int radius = MobileUi.dp(holder.itemView.getContext(), 8);
        ImgUtil.load(MobileUi.safeUrl(video.pic), holder.ivPic, radius, 0, 0, title, ImageView.ScaleType.CENTER_CROP);
        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onItemClick(video);
            }
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        ImageView ivPic;
        TextView tvSource;
        TextView tvName;

        VH(@NonNull View itemView) {
            super(itemView);
            ivPic = itemView.findViewById(R.id.iv_pic);
            tvSource = itemView.findViewById(R.id.tv_source);
            tvName = itemView.findViewById(R.id.tv_name);
        }
    }
}
