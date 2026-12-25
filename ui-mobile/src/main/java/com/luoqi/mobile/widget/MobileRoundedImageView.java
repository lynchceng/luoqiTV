package com.luoqi.mobile.widget;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

import com.luoqi.mobile.R;

/**
 * 手机端圆角海报视图：在 onDraw 阶段按圆角路径裁剪图片本身，
 * 避免仅给 ImageView 设置圆角背景时被 centerCrop 的矩形海报盖住直角。
 * 兼容 API 19+（不依赖 clipToOutline）。
 */
public class MobileRoundedImageView extends AppCompatImageView {
    private final Path clipPath = new Path();
    private final RectF bounds = new RectF();
    private float cornerRadiusPx;

    public MobileRoundedImageView(@NonNull Context context) {
        this(context, null);
    }

    public MobileRoundedImageView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public MobileRoundedImageView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        cornerRadiusPx = 12f * getResources().getDisplayMetrics().density;
        if (attrs != null) {
            TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.MobileRoundedImageView);
            try {
                cornerRadiusPx = a.getDimension(R.styleable.MobileRoundedImageView_mobileCornerRadius, cornerRadiusPx);
            } finally {
                a.recycle();
            }
        }
    }

    public void setCornerRadiusDp(float dp) {
        cornerRadiusPx = Math.max(0f, dp * getResources().getDisplayMetrics().density);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float maxRadius = Math.min(getWidth(), getHeight()) / 2f;
        float radius = Math.min(cornerRadiusPx, maxRadius);
        if (radius <= 0.5f) {
            super.onDraw(canvas);
            return;
        }
        bounds.set(0f, 0f, getWidth(), getHeight());
        clipPath.reset();
        clipPath.addRoundRect(bounds, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clipPath);
        super.onDraw(canvas);
        canvas.restore();
    }
}
