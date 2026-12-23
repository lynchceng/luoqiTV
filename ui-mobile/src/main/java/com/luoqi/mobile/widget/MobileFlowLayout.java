package com.luoqi.mobile.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * 手机端流式标签布局：按可用宽度自动换行，用于搜索历史 / 热门搜索词条。
 */
public class MobileFlowLayout extends ViewGroup {
    private int horizontalSpacing;
    private int verticalSpacing;

    public MobileFlowLayout(Context context) {
        this(context, null);
    }

    public MobileFlowLayout(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public MobileFlowLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float density = context.getResources().getDisplayMetrics().density;
        horizontalSpacing = Math.round(8 * density);
        verticalSpacing = Math.round(8 * density);
    }

    /** 设置水平/垂直间距（dp），用于热门搜索等需要更紧凑排布的场景。 */
    public void setSpacingDp(float horizontalDp, float verticalDp) {
        float density = getResources().getDisplayMetrics().density;
        horizontalSpacing = Math.round(horizontalDp * density);
        verticalSpacing = Math.round(verticalDp * density);
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        int widthSize = MeasureSpec.getSize(widthMeasureSpec);
        int available = widthMode == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE : widthSize - getPaddingLeft() - getPaddingRight();
        int rowWidth = 0;
        int rowHeight = 0;
        int totalHeight = 0;
        int maxLineWidth = 0;
        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            measureChild(child, widthMeasureSpec, heightMeasureSpec);
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            if (rowWidth > 0 && rowWidth + horizontalSpacing + cw > available) {
                maxLineWidth = Math.max(maxLineWidth, rowWidth);
                totalHeight += rowHeight + verticalSpacing;
                rowWidth = cw;
                rowHeight = ch;
            } else {
                if (rowWidth > 0) rowWidth += horizontalSpacing;
                rowWidth += cw;
                rowHeight = Math.max(rowHeight, ch);
            }
        }
        if (rowWidth > 0) {
            maxLineWidth = Math.max(maxLineWidth, rowWidth);
            totalHeight += rowHeight;
        }
        int measuredWidth = widthMode == MeasureSpec.UNSPECIFIED
                ? maxLineWidth + getPaddingLeft() + getPaddingRight() : widthSize;
        int measuredHeight = totalHeight + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(measuredWidth, resolveSize(measuredHeight, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int available = (r - l) - getPaddingLeft() - getPaddingRight();
        int x = getPaddingLeft();
        int y = getPaddingTop();
        int rowHeight = 0;
        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            if (x > getPaddingLeft() && x + cw > getPaddingLeft() + available) {
                x = getPaddingLeft();
                y += rowHeight + verticalSpacing;
                rowHeight = 0;
            }
            child.layout(x, y, x + cw, y + ch);
            x += cw + horizontalSpacing;
            rowHeight = Math.max(rowHeight, ch);
        }
    }
}
