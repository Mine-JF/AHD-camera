package com.example.ahd_camera.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/** Draw a corner mask above the TextureView even on devices that skip outline clipping. */
public final class RoundedPreviewFrame extends FrameLayout {
    private final Path corners = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius;
    private boolean rounded = true;

    public RoundedPreviewFrame(Context context, AttributeSet attrs) {
        super(context, attrs);
        radius = 12 * getResources().getDisplayMetrics().density;
        paint.setColor(0xFF0C141B);
        setClipToOutline(false);
    }

    public void setRounded(boolean rounded) {
        this.rounded = rounded;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        corners.reset();
        corners.setFillType(Path.FillType.EVEN_ODD);
        corners.addRect(0, 0, w, h, Path.Direction.CW);
        corners.addRoundRect(new RectF(0, 0, w, h), radius, radius, Path.Direction.CW);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (rounded) canvas.drawPath(corners, paint);
    }
}
