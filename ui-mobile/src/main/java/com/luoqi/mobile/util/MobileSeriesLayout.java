package com.luoqi.mobile.util;

import android.content.Context;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.View;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.luoqi.mobile.adapter.SeriesAdapter;

/**
 * 选集网格自适应列数：按每条选集名称的实际排版宽度决定占 1 格（4 列）还是 2 格（2 列），
 * 配合可折行的 item_mobile_series.xml，保证长片名/集名完整显示不被省略号截断。
 * 仅用于手机端详情页与播放页选集面板。
 */
public final class MobileSeriesLayout {
    /** 网格总跨度：1 格 = 一行 4 个，2 格 = 一行 2 个。 */
    private static final int TOTAL_SPANS = 4;
    private static final int ITEM_MARGIN_DP = 3;
    private static final int ITEM_PAD_DP = 6;

    private MobileSeriesLayout() {
    }

    public static void bind(final RecyclerView rv, final SeriesAdapter adapter, final float textSizeSp) {
        if (rv == null || adapter == null) return;
        final Context ctx = rv.getContext();
        final float density = ctx.getResources().getDisplayMetrics().density;
        final float textSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                textSizeSp, ctx.getResources().getDisplayMetrics());
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(textSizePx);
        final int marginPx = (int) (ITEM_MARGIN_DP * density);
        final int padPx = (int) (ITEM_PAD_DP * density);

        GridLayoutManager glm = new GridLayoutManager(ctx, TOTAL_SPANS);
        glm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                // 整组统一 2 列或 4 列，不按单条名称混排，避免一行 2 个/4 个交错显得凌乱
                int width = rv.getWidth() > 0 ? rv.getWidth()
                        : ctx.getResources().getDisplayMetrics().widthPixels;
                int usable = width - rv.getPaddingLeft() - rv.getPaddingRight()
                        - marginPx * 2 * TOTAL_SPANS;
                float oneSpanTextWidth = usable / (float) TOTAL_SPANS - padPx * 2;
                int count = adapter.getItemCount();
                for (int i = 0; i < count; i++) {
                    String name = adapter.getName(i);
                    if (paint.measureText(name == null ? "" : name) > oneSpanTextWidth) return 2;
                }
                return 1;
            }
        });
        rv.setLayoutManager(glm);
        rv.setAdapter(adapter);
    }

    /** 数据集变化后清空跨度缓存并重新测量。 */
    public static void invalidate(View rv) {
        if (!(rv instanceof RecyclerView)) return;
        RecyclerView recyclerView = (RecyclerView) rv;
        recyclerView.requestLayout();
    }
}
