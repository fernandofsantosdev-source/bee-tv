package br.com.nexustv.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Fundo minimalista igual ao das prévias aprovadas: só o gradiente
 * escuro tingido pelo tema (34/21/13). Sem colmeia, sem desenho.
 */
public class BeeBackdrop extends Drawable {
    private final int top;
    private final int mid;
    private final int bottom;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public BeeBackdrop(Context context) {
        top = BeeTheme.bgTop(context);
        mid = BeeTheme.bgMid(context);
        bottom = BeeTheme.bgBottom(context);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        int w = b.width();
        int h = b.height();
        if (w <= 0 || h <= 0) return;

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 0, w, h,
            new int[]{top, mid, bottom},
            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(b, paint);

    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter colorFilter) {}
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
