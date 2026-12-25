package com.luoqi.mobile.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.bean.Movie;
import com.github.tvbox.osc.util.ImgUtil;
import com.luoqi.mobile.R;
import com.luoqi.mobile.util.MobileUi;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端影片网格（首页 / 搜索结果共用）：圆角海报 + 左上角角标 + 底部片名。
 */
public class VideoGridAdapter extends RecyclerView.Adapter<VideoGridAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(Movie.Video video);
    }

    private final List<Movie.Video> data = new ArrayList<>();
    private OnItemClickListener listener;
    private int fixedWidthDp = 0;

    /** 横向推荐位使用固定卡片宽度，避免 item 的 match_parent 撑满整屏。 */
    public void setFixedWidthDp(int dp) {
        this.fixedWidthDp = dp;
    }

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    public void setData(List<Movie.Video> list) {
        data.clear();
        if (list != null) data.addAll(list);
        notifyDataSetChanged();
    }

    public void appendData(List<Movie.Video> list) {
        if (list == null || list.isEmpty()) return;
        int start = data.size();
        data.addAll(list);
        notifyItemRangeInserted(start, list.size());
    }

    public List<Movie.Video> getData() {
        return data;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mobile_video, parent, false);
        if (fixedWidthDp > 0) {
            ViewGroup.LayoutParams lp = view.getLayoutParams();
            lp.width = MobileUi.dp(parent.getContext(), fixedWidthDp);
            view.setLayoutParams(lp);
        }
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, final int position) {
        final Movie.Video video = data.get(position);
        holder.tvName.setText(video.name == null ? "" : video.name);
        String note = video.note;
        if (TextUtils.isEmpty(note)) {
            if (video.year > 0) note = String.valueOf(video.year);
            else note = video.type == null ? "" : video.type;
        }
        if (TextUtils.isEmpty(note)) {
            holder.tvNote.setVisibility(View.GONE);
        } else {
            holder.tvNote.setVisibility(View.VISIBLE);
            holder.tvNote.setText(note);
        }
        String label = video.name == null ? "" : video.name;
        int radius = MobileUi.dp(holder.itemView.getContext(), 12);
        ImgUtil.load(MobileUi.safeUrl(video.pic), holder.ivPic, radius, 0, 0, label, ImageView.ScaleType.CENTER_CROP);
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
        TextView tvName;
        TextView tvNote;

        VH(@NonNull View itemView) {
            super(itemView);
            ivPic = itemView.findViewById(R.id.iv_pic);
            tvName = itemView.findViewById(R.id.tv_name);
            tvNote = itemView.findViewById(R.id.tv_note);
        }
    }
}
