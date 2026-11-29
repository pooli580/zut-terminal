package org.zutcampus.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

@SuppressLint("ViewConstructor")
final class LineIcon extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final String shape;

    LineIcon(Context context, String shape, int color) {
        super(context);
        this.shape = shape;
        paint.setColor(color);
        paint.setStrokeWidth(1.6f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.save();
        float scale = Math.min(getWidth(), getHeight()) / 26f;
        canvas.translate((getWidth() - 26 * scale) / 2f, (getHeight() - 26 * scale) / 2f);
        canvas.scale(scale, scale);
        switch (shape) {
            case "calendar":
                canvas.drawRect(4, 6, 22, 22, paint);
                draw(canvas, 4, 11, 22, 11);
                draw(canvas, 9, 3, 9, 8);
                draw(canvas, 17, 3, 17, 8);
                draw(canvas, 8, 16, 11, 16);
                draw(canvas, 15, 16, 18, 16);
                break;
            case "water":
                path.reset();
                path.moveTo(13, 3);
                path.cubicTo(10, 8, 6, 12, 6, 16);
                path.cubicTo(6, 25, 20, 25, 20, 16);
                path.cubicTo(20, 12, 16, 8, 13, 3);
                canvas.drawPath(path, paint);
                canvas.drawArc(9, 12, 18, 20, 93, 64, false, paint);
                break;
            case "shower":
                draw(canvas, 5, 22, 5, 8, 8, 5, 12, 5, 15, 8);
                canvas.drawArc(9, 8, 23, 21, 180, 180, false, paint);
                draw(canvas, 9, 14, 23, 14);
                draw(canvas, 12, 17, 11, 21);
                draw(canvas, 16, 17, 16, 22);
                draw(canvas, 20, 17, 21, 21);
                break;
            case "power":
                draw(canvas, 14, 3, 5, 15, 12, 15, 11, 23, 21, 11, 14, 11, 14, 3);
                break;
            case "home":
                draw(canvas, 3, 12, 13, 4, 23, 12);
                draw(canvas, 6, 11, 6, 22, 20, 22, 20, 11);
                break;
            case "arrow":
                draw(canvas, 6, 20, 20, 6, 11, 6);
                draw(canvas, 20, 6, 20, 15);
                break;
            case "right":
                draw(canvas, 10, 6, 17, 13, 10, 20);
                break;
            case "left":
                draw(canvas, 16, 6, 9, 13, 16, 20);
                break;
            case "building":
                draw(canvas, 4, 21, 4, 10, 13, 4, 22, 10, 22, 21);
                draw(canvas, 2, 21, 24, 21);
                draw(canvas, 8, 21, 8, 11, 18, 11, 18, 21);
                draw(canvas, 11, 21, 11, 16, 15, 16, 15, 21);
                break;
            default:
                break;
        }
        canvas.restore();
    }

    private void draw(Canvas canvas, float... points) {
        path.reset();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
        canvas.drawPath(path, paint);
    }
}
