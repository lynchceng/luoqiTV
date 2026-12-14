package com.github.tvbox.osc.ui.adapter;

import android.view.View;

import com.chad.library.adapter.base.BaseQuickAdapter;
import com.chad.library.adapter.base.BaseViewHolder;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.bean.MovieSort;

import java.util.ArrayList;

/**
 * @author pj567
 * @date :2020/12/21
 * @description:
 */
public class SortAdapter extends BaseQuickAdapter<MovieSort.SortData, BaseViewHolder> {
    public SortAdapter() {
        super(R.layout.item_home_sort, new ArrayList<>());
    }

    @Override
    protected void convert(BaseViewHolder helper, MovieSort.SortData item) {
        helper.setText(R.id.tvTitle, item.name);
        // 给首项稳定 ID，供首页海报区向上定位到“主页”分类
        helper.itemView.setId(helper.getAdapterPosition() == 0 ? R.id.first_sort_item : View.NO_ID);
        // 分类条向上直接回到顶部工具栏第一个按钮“站点”，再向右依次经过直播/搜索/历史/收藏/设置
        helper.itemView.setNextFocusUpId(R.id.navSource);
    }
}