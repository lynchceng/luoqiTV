package com.luoqi.mobile.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.util.ImgUtil;
import com.luoqi.mobile.R;
import com.luoqi.mobile.model.SimpleVod;
import com.luoqi.mobile.util.MobileUi;

import java.util.ArrayList;
import java.util.List;

/**
 * 历史 / 收藏 3 列海报网格适配器：竖向海报 + 底部观看进度 + 片名。
 */
public class SimpleVodAdapter extends RecyclerView.Adapter<SimpleVodAdapter.VH> {
    public interface Listener {
        void onClick(SimpleVod item);

        void onLongClick(SimpleVod item);
    }

    private final List<SimpleVod> data = new ArrayList<>();
    private Listener listener;

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setData(List<SimpleVod> list) {
        data.clear();
        if (list != null) data.addAll(list);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mobile_vod, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, final int position) {
        final SimpleVod item = data.get(position);
        holder.tvName.setText(item.name == null ? "" : item.name);
        boolean hasSub = !TextUtils.isEmpty(item.sub);
        holder.tvSub.setText(hasSub ? item.sub : "");
        holder.tvSub.setVisibility(hasSub ? View.VISIBLE : View.GONE);
        holder.viewSubBg.setVisibility(hasSub ? View.VISIBLE : View.GONE);
        int radius = MobileUi.dp(holder.itemView.getContext(), 12);
        ImgUtil.load(MobileUi.safeUrl(item.pic), holder.ivPic, radius, 0, 0, item.name, ImageView.ScaleType.CENTER_CROP);
        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onClick(item);
            }
        });
        holder.itemView.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (listener != null) {
                    listener.onLongClick(item);
                    return true;
                }
                return false;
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
        TextView tvSub;
        View viewSubBg;

        VH(@NonNull View itemView) {
            super(itemView);
            ivPic = itemView.findViewById(R.id.iv_pic);
            tvName = itemView.findViewById(R.id.tv_name);
            tvSub = itemView.findViewById(R.id.tv_sub);
            viewSubBg = itemView.findViewById(R.id.view_sub_bg);
        }
    }
}
