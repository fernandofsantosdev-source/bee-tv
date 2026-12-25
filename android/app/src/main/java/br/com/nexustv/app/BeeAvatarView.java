package br.com.nexustv.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Avatar de perfil desenhado de verdade (nada de emoji): um inseto por
 * perfil, arte vetorial propria, nitida em qualquer tamanho de disco.
 * Indices casam com BeeNativeStore.AVATARS.
 */
public class BeeAvatarView extends View {
    public static final String[] NAMES = {
        "Abelha", "Borboleta", "Joaninha", "Gafanhoto", "Lagarta",
        "Formiga", "Aranha", "Escorpião", "Besouro", "Caracol"
    };

    public static final int STYLE_KIDS = 0;
    public static final int STYLE_ADULT = 1;

    private int index;
    private int style = STYLE_ADULT;
    private boolean ring;
    private int ringColor = Color.WHITE;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public BeeAvatarView(Context context, int index) {
        super(context);
        this.index = Math.max(0, Math.min(NAMES.length - 1, index));
    }

    public void setAvatarIndex(int index) {
        this.index = Math.max(0, Math.min(NAMES.length - 1, index));
        invalidate();
    }

    public int avatarIndex() { return index; }

    public void setStyle(int style) {
        this.style = style;
        invalidate();
    }

    public int style() { return style; }

    public void setRing(boolean ring, int color) {
        this.ring = ring;
        this.ringColor = color;
        invalidate();
    }

    private int baseColor() {
        return Color.parseColor(BeeNativeStore.AVATARS[index][1]);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = Math.min(getWidth(), getHeight());
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float r = size / 2f;
        float u = size / 100f;
        int base = baseColor();

        canvas.save();
        Path clip = new Path();
        clip.addCircle(cx, cy, r, Path.Direction.CW);
        canvas.clipPath(clip);

        paint.setStyle(Paint.Style.FILL);
        if (style == STYLE_ADULT) {
            paint.setShader(new RadialGradient(cx, cy - r * 0.25f, r * 1.55f,
                new int[]{BeeTheme.shade(base, 58), 0xFF101014, 0xFF08080A},
                new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        } else {
            paint.setShader(new RadialGradient(cx - r * 0.45f, cy - r * 0.55f,
                r * 1.9f,
                new int[]{BeeTheme.blend(base, 0.02), BeeTheme.blend(base, 0.38),
                    BeeTheme.blend(base, 0.62)},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        }
        canvas.drawCircle(cx, cy, r, paint);
        paint.setShader(null);

        // Pontinhos de brilho no fundo (so no infantil).
        paint.setColor(Color.argb(style == STYLE_ADULT ? 0 : 46, 255, 255, 255));
        float[][] dots = {{22, 24, 2.2f}, {80, 18, 1.7f}, {88, 44, 2.4f},
            {14, 58, 1.6f}, {70, 84, 1.8f}, {30, 86, 1.4f}};
        for (float[] d : dots) {
            canvas.drawCircle(cx + (d[0] - 50) * u, cy + (d[1] - 50) * u,
                d[2] * u, paint);
        }

        // Sombra no chao (so no infantil).
        paint.setColor(Color.argb(style == STYLE_ADULT ? 0 : 70, 0, 0, 0));
        canvas.drawOval(new RectF(cx - 30 * u, cy + 30 * u,
            cx + 30 * u, cy + 40 * u), paint);

        if (style == STYLE_ADULT) {
            drawAdultEmblem(canvas, cx, cy, u, base);
            canvas.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, u * 1.1f));
            paint.setColor(Color.argb(90, 255, 255, 255));
            canvas.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
            if (ring) {
                paint.setStrokeWidth(u * 3.4f);
                paint.setColor(ringColor);
                canvas.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            return;
        }
        switch (index) {
            case 0: drawBee(canvas, cx, cy, u); break;
            case 1: drawButterfly(canvas, cx, cy, u); break;
            case 2: drawLadybug(canvas, cx, cy, u); break;
            case 3: drawGrasshopper(canvas, cx, cy, u); break;
            case 4: drawCaterpillar(canvas, cx, cy, u); break;
            case 5: drawAnt(canvas, cx, cy, u); break;
            case 6: drawSpider(canvas, cx, cy, u); break;
            case 7: drawScorpion(canvas, cx, cy, u); break;
            case 8: drawBeetle(canvas, cx, cy, u); break;
            default: drawSnail(canvas, cx, cy, u); break;
        }
        canvas.restore();

        // Borda interna suave + anel de foco/selecao.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f, u * 1.1f));
        paint.setColor(Color.argb(110, 255, 255, 255));
        canvas.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
        if (ring) {
            paint.setStrokeWidth(u * 3.4f);
            paint.setColor(ringColor);
            canvas.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    // ---------- adulto: emblema serio, geometrico, traco metalico ----------
    private int lighten(int color, float amount) {
        return Color.rgb(
            Math.min(255, (int) (Color.red(color)
                + (255 - Color.red(color)) * amount)),
            Math.min(255, (int) (Color.green(color)
                + (255 - Color.green(color)) * amount)),
            Math.min(255, (int) (Color.blue(color)
                + (255 - Color.blue(color)) * amount)));
    }

    private void emblemStroke(Canvas c, Path path, float width, int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(color);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawAdultEmblem(Canvas c, float cx, float cy, float u,
                                 int base) {
        int metal = lighten(base, 0.22f);
        int pale = lighten(base, 0.62f);
        int deep = BeeTheme.blend(base, 0.35);
        // Anel fino interno, cara de selo premium.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.1f * u);
        paint.setColor(Color.argb(120, Color.red(metal),
            Color.green(metal), Color.blue(metal)));
        c.drawCircle(cx, cy, 41 * u, paint);
        paint.setStyle(Paint.Style.FILL);

        switch (index) {
            case 0: { // Abelha: hexagono + listras + asas angulares
                for (int side = -1; side <= 1; side += 2) {
                    Path wing = new Path();
                    wing.moveTo(cx + side * 8 * u, cy - 14 * u);
                    wing.lineTo(cx + side * 34 * u, cy - 26 * u);
                    wing.lineTo(cx + side * 30 * u, cy - 6 * u);
                    wing.lineTo(cx + side * 10 * u, cy - 2 * u);
                    wing.close();
                    paint.setColor(Color.argb(70, Color.red(pale),
                        Color.green(pale), Color.blue(pale)));
                    c.drawPath(wing, paint);
                    emblemStroke(c, wing, 1.6f * u, metal);
                }
                Path hex = new Path();
                for (int i = 0; i < 6; i++) {
                    double a = Math.PI / 3 * i - Math.PI / 2;
                    float x = cx + (float) Math.cos(a) * 21 * u;
                    float y = cy + 2 * u + (float) Math.sin(a) * 25 * u;
                    if (i == 0) hex.moveTo(x, y); else hex.lineTo(x, y);
                }
                hex.close();
                paint.setColor(deep);
                c.drawPath(hex, paint);
                emblemStroke(c, hex, 2.6f * u, metal);
                line(c, cx - 15 * u, cy - 4 * u, cx + 15 * u, cy - 4 * u,
                    4.6f * u, metal);
                line(c, cx - 17 * u, cy + 8 * u, cx + 17 * u, cy + 8 * u,
                    4.6f * u, metal);
                line(c, cx - 11 * u, cy + 19 * u, cx + 11 * u, cy + 19 * u,
                    4.6f * u, metal);
                circle(c, cx, cy - 16 * u, 3.4f * u, pale);
                break;
            }
            case 1: { // Borboleta simetrica
                for (int side = -1; side <= 1; side += 2) {
                    Path upper = new Path();
                    upper.moveTo(cx, cy - 8 * u);
                    upper.cubicTo(cx + side * 18 * u, cy - 34 * u,
                        cx + side * 38 * u, cy - 30 * u,
                        cx + side * 34 * u, cy - 8 * u);
                    upper.cubicTo(cx + side * 30 * u, cy + 4 * u,
                        cx + side * 12 * u, cy + 2 * u, cx, cy - 2 * u);
                    upper.close();
                    paint.setColor(Color.argb(120, Color.red(deep),
                        Color.green(deep), Color.blue(deep)));
                    c.drawPath(upper, paint);
                    emblemStroke(c, upper, 2.2f * u, metal);
                    Path lower = new Path();
                    lower.moveTo(cx, cy + 4 * u);
                    lower.cubicTo(cx + side * 26 * u, cy + 2 * u,
                        cx + side * 34 * u, cy + 16 * u,
                        cx + side * 24 * u, cy + 28 * u);
                    lower.cubicTo(cx + side * 14 * u, cy + 34 * u,
                        cx + side * 4 * u, cy + 22 * u, cx, cy + 12 * u);
                    lower.close();
                    emblemStroke(c, lower, 2.2f * u, pale);
                    circle(c, cx + side * 21 * u, cy - 15 * u, 3.6f * u, pale);
                    curve(c, cx, cy - 20 * u, cx + side * 8 * u, cy - 34 * u,
                        cx + side * 17 * u, cy - 36 * u, 2f * u, metal);
                    circle(c, cx + side * 18 * u, cy - 36 * u, 2.6f * u, metal);
                }
                line(c, cx, cy - 22 * u, cx, cy + 26 * u, 5f * u, metal);
                circle(c, cx, cy - 24 * u, 4.6f * u, pale);
                break;
            }
            case 2: { // Joaninha minimalista
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.6f * u);
                paint.setColor(metal);
                c.drawCircle(cx, cy + 4 * u, 27 * u, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(90, Color.red(deep),
                    Color.green(deep), Color.blue(deep)));
                c.drawCircle(cx, cy + 4 * u, 26 * u, paint);
                line(c, cx, cy - 20 * u, cx, cy + 31 * u, 2.4f * u, metal);
                float[][] spots = {{-14, -2, 4.4f}, {14, -2, 4.4f},
                    {-17, 15, 3.8f}, {17, 15, 3.8f}, {-8, 24, 3f}, {8, 24, 3f}};
                for (float[] sp : spots) {
                    circle(c, cx + sp[0] * u, cy + sp[1] * u, sp[2] * u, pale);
                }
                oval(c, cx, cy - 24 * u, 30 * u, 17 * u, 0, deep);
                emblemStroke(c, circlePath(cx, cy - 24 * u, 15 * u),
                    2f * u, metal);
                break;
            }
            case 3: { // Gafanhoto angular
                for (int side = -1; side <= 1; side += 2) {
                    Path leg = new Path();
                    leg.moveTo(cx + side * 8 * u, cy + 8 * u);
                    leg.lineTo(cx + side * 34 * u, cy - 14 * u);
                    leg.lineTo(cx + side * 30 * u, cy + 28 * u);
                    emblemStroke(c, leg, 3.4f * u, metal);
                    curve(c, cx + side * 4 * u, cy - 24 * u,
                        cx + side * 16 * u, cy - 40 * u,
                        cx + side * 30 * u, cy - 40 * u, 2f * u, pale);
                }
                Path body = new Path();
                body.moveTo(cx, cy - 28 * u);
                body.lineTo(cx + 13 * u, cy - 6 * u);
                body.lineTo(cx + 9 * u, cy + 28 * u);
                body.lineTo(cx - 9 * u, cy + 28 * u);
                body.lineTo(cx - 13 * u, cy - 6 * u);
                body.close();
                paint.setColor(Color.argb(110, Color.red(deep),
                    Color.green(deep), Color.blue(deep)));
                c.drawPath(body, paint);
                emblemStroke(c, body, 2.4f * u, metal);
                line(c, cx, cy - 18 * u, cx, cy + 24 * u, 2f * u, pale);
                circle(c, cx - 7 * u, cy - 16 * u, 3f * u, pale);
                circle(c, cx + 7 * u, cy - 16 * u, 3f * u, pale);
                break;
            }
            case 4: { // Lagarta: arcos segmentados
                float[][] seg = {{24, 16, 12}, {8, 10, 14}, {-9, 5, 15.5f},
                    {-24, -4, 16}};
                for (int i = 0; i < seg.length; i++) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2.6f * u);
                    paint.setColor(i == seg.length - 1 ? pale : metal);
                    c.drawCircle(cx + seg[i][0] * u, cy + seg[i][1] * u,
                        seg[i][2] * u, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                line(c, cx - 34 * u, cy + 28 * u, cx + 36 * u, cy + 28 * u,
                    2.2f * u, metal);
                curve(c, cx - 28 * u, cy - 18 * u, cx - 34 * u, cy - 30 * u,
                    cx - 40 * u, cy - 30 * u, 2f * u, pale);
                curve(c, cx - 20 * u, cy - 19 * u, cx - 20 * u, cy - 32 * u,
                    cx - 26 * u, cy - 36 * u, 2f * u, pale);
                circle(c, cx - 29 * u, cy - 7 * u, 3f * u, pale);
                break;
            }
            case 5: { // Formiga: tres circulos + pernas
                for (int side = -1; side <= 1; side += 2) {
                    for (int i = 0; i < 3; i++) {
                        Path leg = new Path();
                        leg.moveTo(cx + side * 5 * u, cy + (-2 + i * 9) * u);
                        leg.lineTo(cx + side * 26 * u, cy + (-8 + i * 10) * u);
                        leg.lineTo(cx + side * 32 * u, cy + (8 + i * 10) * u);
                        emblemStroke(c, leg, 2.8f * u, metal);
                    }
                    curve(c, cx - 12 * u + side * 4 * u, cy - 26 * u,
                        cx - 12 * u + side * 14 * u, cy - 38 * u,
                        cx - 12 * u + side * 22 * u, cy - 36 * u, 2f * u, pale);
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.8f * u);
                paint.setColor(metal);
                c.drawCircle(cx + 18 * u, cy + 18 * u, 17 * u, paint);
                c.drawCircle(cx + 2 * u, cy + 4 * u, 11 * u, paint);
                paint.setColor(pale);
                c.drawCircle(cx - 13 * u, cy - 13 * u, 15 * u, paint);
                paint.setStyle(Paint.Style.FILL);
                circle(c, cx - 18 * u, cy - 16 * u, 3f * u, pale);
                break;
            }
            case 6: { // Aranha geometrica
                for (int side = -1; side <= 1; side += 2) {
                    for (int i = 0; i < 4; i++) {
                        Path leg = new Path();
                        float y = cy + (-14 + i * 10) * u;
                        leg.moveTo(cx + side * 12 * u, y);
                        leg.lineTo(cx + side * 34 * u, y - 16 * u);
                        leg.lineTo(cx + side * 38 * u, y + 10 * u);
                        emblemStroke(c, leg, 3f * u, metal);
                    }
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.8f * u);
                paint.setColor(metal);
                c.drawCircle(cx, cy + 13 * u, 20 * u, paint);
                paint.setColor(pale);
                c.drawCircle(cx, cy - 13 * u, 13 * u, paint);
                paint.setStyle(Paint.Style.FILL);
                circle(c, cx, cy + 13 * u, 4.4f * u, pale);
                circle(c, cx - 5 * u, cy - 15 * u, 2.6f * u, pale);
                circle(c, cx + 5 * u, cy - 15 * u, 2.6f * u, pale);
                break;
            }
            case 7: { // Escorpiao
                Path tail = new Path();
                tail.moveTo(cx + 16 * u, cy + 16 * u);
                tail.cubicTo(cx + 42 * u, cy + 4 * u,
                    cx + 40 * u, cy - 26 * u, cx + 24 * u, cy - 32 * u);
                emblemStroke(c, tail, 6.5f * u, metal);
                Path sting = new Path();
                sting.moveTo(cx + 16 * u, cy - 38 * u);
                sting.lineTo(cx + 30 * u, cy - 38 * u);
                sting.lineTo(cx + 21 * u, cy - 26 * u);
                sting.close();
                paint.setColor(pale);
                c.drawPath(sting, paint);
                for (int side = -1; side <= 1; side += 2) {
                    Path arm = new Path();
                    arm.moveTo(cx + side * 12 * u, cy + 2 * u);
                    arm.lineTo(cx + side * 32 * u, cy - 6 * u);
                    emblemStroke(c, arm, 5f * u, metal);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3f * u);
                    paint.setColor(pale);
                    c.drawCircle(cx + side * 34 * u, cy - 14 * u, 9 * u, paint);
                    paint.setStyle(Paint.Style.FILL);
                    line(c, cx + side * 13 * u, cy + 20 * u,
                        cx + side * 28 * u, cy + 32 * u, 3f * u, metal);
                }
                oval(c, cx, cy + 12 * u, 34 * u, 40 * u, 0,
                    Color.argb(110, Color.red(deep),
                        Color.green(deep), Color.blue(deep)));
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.6f * u);
                paint.setColor(metal);
                c.drawOval(new RectF(cx - 17 * u, cy - 8 * u,
                    cx + 17 * u, cy + 32 * u), paint);
                paint.setStyle(Paint.Style.FILL);
                circle(c, cx, cy - 14 * u, 11 * u, deep);
                emblemStroke(c, circlePath(cx, cy - 14 * u, 11 * u),
                    2.2f * u, pale);
                break;
            }
            case 8: { // Besouro com chifre
                for (int side = -1; side <= 1; side += 2) {
                    for (int i = 0; i < 3; i++) {
                        Path leg = new Path();
                        float y = cy + (-6 + i * 13) * u;
                        leg.moveTo(cx + side * 18 * u, y);
                        leg.lineTo(cx + side * 34 * u, y - 4 * u);
                        leg.lineTo(cx + side * 37 * u, y + 10 * u);
                        emblemStroke(c, leg, 3f * u, metal);
                    }
                }
                curve(c, cx, cy - 26 * u, cx + 3 * u, cy - 42 * u,
                    cx + 15 * u, cy - 44 * u, 4.4f * u, pale);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.8f * u);
                paint.setColor(metal);
                c.drawOval(new RectF(cx - 23 * u, cy - 16 * u,
                    cx + 23 * u, cy + 34 * u), paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(90, Color.red(deep),
                    Color.green(deep), Color.blue(deep)));
                c.drawOval(new RectF(cx - 22 * u, cy - 15 * u,
                    cx + 22 * u, cy + 33 * u), paint);
                line(c, cx, cy - 14 * u, cx, cy + 33 * u, 2.4f * u, metal);
                curve(c, cx - 20 * u, cy + 2 * u, cx - 10 * u, cy + 12 * u,
                    cx - 19 * u, cy + 24 * u, 2f * u, pale);
                curve(c, cx + 20 * u, cy + 2 * u, cx + 10 * u, cy + 12 * u,
                    cx + 19 * u, cy + 24 * u, 2f * u, pale);
                circle(c, cx, cy - 20 * u, 11 * u, deep);
                emblemStroke(c, circlePath(cx, cy - 20 * u, 11 * u),
                    2.2f * u, pale);
                break;
            }
            default: { // Caracol: espiral + corpo
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(metal);
                for (float rr = 26; rr >= 7; rr -= 6.3f) {
                    paint.setStrokeWidth(2.6f * u);
                    c.drawCircle(cx - 12 * u, cy + 2 * u, rr * u, paint);
                }
                paint.setStyle(Paint.Style.FILL);
                Path body = new Path();
                body.moveTo(cx - 34 * u, cy + 30 * u);
                body.lineTo(cx + 34 * u, cy + 30 * u);
                body.cubicTo(cx + 38 * u, cy + 18 * u,
                    cx + 30 * u, cy + 2 * u, cx + 24 * u, cy - 6 * u);
                emblemStroke(c, body, 4.4f * u, pale);
                for (int side = -1; side <= 1; side += 2) {
                    curve(c, cx + (24 + side * 4) * u, cy - 6 * u,
                        cx + (26 + side * 8) * u, cy - 22 * u,
                        cx + (25 + side * 10) * u, cy - 30 * u, 2.4f * u, pale);
                    circle(c, cx + (25 + side * 10) * u, cy - 32 * u,
                        3.4f * u, pale);
                }
                break;
            }
        }
    }

    private Path circlePath(float cx, float cy, float r) {
        Path path = new Path();
        path.addCircle(cx, cy, r, Path.Direction.CW);
        return path;
    }

    // ---------- pecas comuns ----------
    private void oval(Canvas c, float cx, float cy, float w, float h,
                      float angle, int color) {
        c.save();
        c.rotate(angle, cx, cy);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawOval(new RectF(cx - w / 2f, cy - h / 2f,
            cx + w / 2f, cy + h / 2f), paint);
        c.restore();
    }

    private void circle(Canvas c, float cx, float cy, float r, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawCircle(cx, cy, r, paint);
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2,
                      float width, int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
        c.drawLine(x1, y1, x2, y2, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void curve(Canvas c, float x1, float y1, float qx, float qy,
                       float x2, float y2, float width, int color) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.quadTo(qx, qy, x2, y2);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Olhos grandes com brilho + sorriso + bochecha. */
    private void face(Canvas c, float cx, float cy, float u, float eyeGap,
                      float eyeR, int mouthColor) {
        for (int side = -1; side <= 1; side += 2) {
            float ex = cx + side * eyeGap * u;
            oval(c, ex, cy, eyeR * 1.7f * u, eyeR * 2.1f * u, 0, Color.WHITE);
            circle(c, ex + side * eyeR * 0.18f * u, cy + eyeR * 0.15f * u,
                eyeR * 0.62f * u, 0xFF1A1207);
            circle(c, ex - eyeR * 0.22f * u, cy - eyeR * 0.34f * u,
                eyeR * 0.24f * u, Color.WHITE);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.7f * u);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(mouthColor);
        RectF mouth = new RectF(cx - 5.5f * u, cy + 2.2f * u,
            cx + 5.5f * u, cy + 9.5f * u);
        c.drawArc(mouth, 18, 144, false, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(105, 255, 120, 140));
        c.drawOval(new RectF(cx - (eyeGap + 6.5f) * u, cy + 3.4f * u,
            cx - (eyeGap + 1.5f) * u, cy + 7.4f * u), paint);
        c.drawOval(new RectF(cx + (eyeGap + 1.5f) * u, cy + 3.4f * u,
            cx + (eyeGap + 6.5f) * u, cy + 7.4f * u), paint);
    }

    private void antennae(Canvas c, float cx, float topY, float u,
                          float spread, int color) {
        for (int side = -1; side <= 1; side += 2) {
            curve(c, cx + side * 4 * u, topY,
                cx + side * spread * 0.7f * u, topY - 11 * u,
                cx + side * spread * u, topY - 15 * u, 2.1f * u, color);
            circle(c, cx + side * spread * u, topY - 15.5f * u, 3.1f * u, color);
        }
    }

    // ---------- cada inseto ----------
    private void drawBee(Canvas c, float cx, float cy, float u) {
        oval(c, cx - 24 * u, cy - 16 * u, 34 * u, 19 * u, -32,
            Color.argb(215, 235, 248, 255));
        oval(c, cx + 24 * u, cy - 16 * u, 34 * u, 19 * u, 32,
            Color.argb(215, 235, 248, 255));
        antennae(c, cx, cy - 24 * u, u, 13, 0xFF2A1D05);
        // Corpo
        oval(c, cx, cy + 4 * u, 52 * u, 60 * u, 0, 0xFFFFC400);
        c.save();
        Path bodyClip = new Path();
        bodyClip.addOval(new RectF(cx - 26 * u, cy - 26 * u,
            cx + 26 * u, cy + 34 * u), Path.Direction.CW);
        c.clipPath(bodyClip);
        paint.setColor(0xFF241A04);
        c.drawRect(cx - 28 * u, cy + 8 * u, cx + 28 * u, cy + 16 * u, paint);
        c.drawRect(cx - 28 * u, cy + 22 * u, cx + 28 * u, cy + 30 * u, paint);
        paint.setColor(Color.argb(70, 255, 255, 255));
        c.drawOval(new RectF(cx - 22 * u, cy - 26 * u,
            cx - 4 * u, cy + 2 * u), paint);
        c.restore();
        // Ferrao
        Path sting = new Path();
        sting.moveTo(cx - 5 * u, cy + 32 * u);
        sting.lineTo(cx + 5 * u, cy + 32 * u);
        sting.lineTo(cx, cy + 42 * u);
        sting.close();
        paint.setColor(0xFF241A04);
        c.drawPath(sting, paint);
        face(c, cx, cy - 8 * u, u, 9.5f, 5.6f, 0xFF3A2A05);
    }

    private void drawButterfly(Canvas c, float cx, float cy, float u) {
        oval(c, cx - 23 * u, cy - 15 * u, 42 * u, 34 * u, -28, 0xFFB388FF);
        oval(c, cx + 23 * u, cy - 15 * u, 42 * u, 34 * u, 28, 0xFFB388FF);
        oval(c, cx - 20 * u, cy + 14 * u, 34 * u, 27 * u, 24, 0xFFFF8A80);
        oval(c, cx + 20 * u, cy + 14 * u, 34 * u, 27 * u, -24, 0xFFFF8A80);
        circle(c, cx - 27 * u, cy - 18 * u, 5.2f * u, 0xFFFFD54F);
        circle(c, cx + 27 * u, cy - 18 * u, 5.2f * u, 0xFFFFD54F);
        circle(c, cx - 18 * u, cy + 13 * u, 4f * u, Color.argb(200, 255, 255, 255));
        circle(c, cx + 18 * u, cy + 13 * u, 4f * u, Color.argb(200, 255, 255, 255));
        antennae(c, cx, cy - 24 * u, u, 14, 0xFF311B4D);
        oval(c, cx, cy + 8 * u, 17 * u, 46 * u, 0, 0xFF4527A0);
        circle(c, cx, cy - 17 * u, 12.5f * u, 0xFF5E35B1);
        face(c, cx, cy - 18 * u, u, 5.4f, 3.6f, Color.WHITE);
    }

    private void drawLadybug(Canvas c, float cx, float cy, float u) {
        for (int side = -1; side <= 1; side += 2) {
            line(c, cx + side * 20 * u, cy + 12 * u,
                cx + side * 34 * u, cy + 24 * u, 3.4f * u, 0xFF1C0A0A);
            line(c, cx + side * 23 * u, cy - 2 * u,
                cx + side * 37 * u, cy + 4 * u, 3.4f * u, 0xFF1C0A0A);
        }
        antennae(c, cx, cy - 27 * u, u, 12, 0xFF1C0A0A);
        oval(c, cx, cy + 6 * u, 58 * u, 58 * u, 0, 0xFFE53935);
        oval(c, cx - 13 * u, cy - 8 * u, 26 * u, 18 * u, -24,
            Color.argb(80, 255, 255, 255));
        line(c, cx, cy - 16 * u, cx, cy + 34 * u, 3f * u, 0xFF7F1010);
        float[][] spots = {{-16, 2, 5}, {16, 2, 5}, {-19, 18, 4.2f},
            {19, 18, 4.2f}, {-8, 26, 3.6f}, {8, 26, 3.6f}};
        for (float[] sp : spots) {
            circle(c, cx + sp[0] * u, cy + sp[1] * u, sp[2] * u, 0xFF2B0D0D);
        }
        oval(c, cx, cy - 21 * u, 34 * u, 24 * u, 0, 0xFF241016);
        face(c, cx, cy - 22 * u, u, 7f, 4.2f, Color.WHITE);
    }

    private void drawGrasshopper(Canvas c, float cx, float cy, float u) {
        // Pernas longas dobradas
        for (int side = -1; side <= 1; side += 2) {
            curve(c, cx + side * 12 * u, cy + 16 * u,
                cx + side * 38 * u, cy - 4 * u,
                cx + side * 33 * u, cy + 32 * u, 4.4f * u, 0xFF2E7D32);
            line(c, cx + side * 14 * u, cy + 24 * u,
                cx + side * 28 * u, cy + 36 * u, 3.2f * u, 0xFF2E7D32);
        }
        antennae(c, cx, cy - 28 * u, u, 20, 0xFF1B4D22);
        oval(c, cx, cy + 12 * u, 40 * u, 44 * u, 0, 0xFF66BB6A);
        oval(c, cx, cy + 16 * u, 27 * u, 34 * u, 0, 0xFFA5D6A7);
        oval(c, cx, cy - 14 * u, 42 * u, 40 * u, 0, 0xFF43A047);
        oval(c, cx - 11 * u, cy - 24 * u, 18 * u, 12 * u, -20,
            Color.argb(80, 255, 255, 255));
        face(c, cx, cy - 15 * u, u, 10.5f, 6.2f, 0xFF123D18);
    }

    private void drawCaterpillar(Canvas c, float cx, float cy, float u) {
        // Folha
        oval(c, cx + 4 * u, cy + 30 * u, 74 * u, 17 * u, -6, 0xFF2E7D32);
        line(c, cx - 28 * u, cy + 33 * u, cx + 36 * u, cy + 26 * u,
            1.8f * u, Color.argb(150, 255, 255, 255));
        // Segmentos
        float[][] seg = {{26, 18, 13}, {10, 12, 15}, {-7, 7, 16.5f}};
        int[] greens = {0xFF7CB342, 0xFF8BC34A, 0xFF9CCC65};
        for (int i = 0; i < seg.length; i++) {
            circle(c, cx + seg[i][0] * u, cy + seg[i][1] * u,
                seg[i][2] * u, greens[i]);
            circle(c, cx + seg[i][0] * u, cy + (seg[i][1] - 6) * u,
                3f * u, Color.argb(120, 255, 241, 118));
        }
        antennae(c, cx - 22 * u, cy - 24 * u, u, 10, 0xFF33691E);
        circle(c, cx - 22 * u, cy - 10 * u, 19 * u, 0xFFAED581);
        face(c, cx - 22 * u, cy - 12 * u, u, 7.4f, 4.8f, 0xFF274E13);
    }

    private void drawAnt(Canvas c, float cx, float cy, float u) {
        for (int side = -1; side <= 1; side += 2) {
            curve(c, cx + side * 6 * u, cy + 14 * u,
                cx + side * 26 * u, cy + 16 * u,
                cx + side * 30 * u, cy + 34 * u, 3.2f * u, 0xFF3E2723);
            curve(c, cx + side * 4 * u, cy + 4 * u,
                cx + side * 24 * u, cy + 2 * u,
                cx + side * 32 * u, cy + 18 * u, 3.2f * u, 0xFF3E2723);
        }
        antennae(c, cx, cy - 30 * u, u, 15, 0xFF2D1A12);
        oval(c, cx + 17 * u, cy + 18 * u, 36 * u, 30 * u, 24, 0xFF6D4C41);
        oval(c, cx + 2 * u, cy + 6 * u, 24 * u, 30 * u, 18, 0xFF795548);
        oval(c, cx + 12 * u, cy + 12 * u, 16 * u, 10 * u, 24,
            Color.argb(70, 255, 255, 255));
        circle(c, cx - 13 * u, cy - 14 * u, 19 * u, 0xFF8D6E63);
        face(c, cx - 13 * u, cy - 16 * u, u, 7.6f, 5f, 0xFF2D1A12);
    }

    private void drawSpider(Canvas c, float cx, float cy, float u) {
        // Teia atras
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.1f * u);
        paint.setColor(Color.argb(70, 255, 255, 255));
        for (int i = 0; i < 6; i++) {
            double a = Math.PI * i / 3.0;
            c.drawLine(cx, cy, cx + (float) Math.cos(a) * 48 * u,
                cy + (float) Math.sin(a) * 48 * u, paint);
        }
        for (float rr = 16; rr <= 44; rr += 14) {
            c.drawCircle(cx, cy, rr * u, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 4; i++) {
                float y = cy + (-16 + i * 11) * u;
                curve(c, cx + side * 15 * u, y,
                    cx + side * 38 * u, y - 14 * u,
                    cx + side * 42 * u, y + 12 * u, 3.6f * u, 0xFF263238);
            }
        }
        oval(c, cx, cy + 14 * u, 44 * u, 42 * u, 0, 0xFF37474F);
        circle(c, cx, cy + 10 * u, 7 * u, 0xFFEF5350);
        circle(c, cx, cy - 13 * u, 17 * u, 0xFF455A64);
        face(c, cx, cy - 15 * u, u, 6.8f, 4.6f, Color.WHITE);
        circle(c, cx - 13 * u, cy - 22 * u, 2.2f * u, Color.WHITE);
        circle(c, cx + 13 * u, cy - 22 * u, 2.2f * u, Color.WHITE);
        // Presas
        Path fangL = new Path();
        fangL.moveTo(cx - 7 * u, cy - 3 * u);
        fangL.lineTo(cx - 3 * u, cy - 3 * u);
        fangL.lineTo(cx - 5 * u, cy + 3 * u);
        fangL.close();
        Path fangR = new Path();
        fangR.moveTo(cx + 3 * u, cy - 3 * u);
        fangR.lineTo(cx + 7 * u, cy - 3 * u);
        fangR.lineTo(cx + 5 * u, cy + 3 * u);
        fangR.close();
        paint.setColor(Color.WHITE);
        c.drawPath(fangL, paint);
        c.drawPath(fangR, paint);
    }

    private void drawScorpion(Canvas c, float cx, float cy, float u) {
        // Cauda curvada por cima
        curve(c, cx + 18 * u, cy + 14 * u,
            cx + 44 * u, cy - 6 * u,
            cx + 30 * u, cy - 30 * u, 8.5f * u, 0xFFEF6C00);
        circle(c, cx + 34 * u, cy - 16 * u, 7.5f * u, 0xFFF57C00);
        circle(c, cx + 38 * u, cy - 2 * u, 7f * u, 0xFFFB8C00);
        Path sting = new Path();
        sting.moveTo(cx + 24 * u, cy - 34 * u);
        sting.lineTo(cx + 36 * u, cy - 36 * u);
        sting.lineTo(cx + 27 * u, cy - 24 * u);
        sting.close();
        paint.setColor(0xFF4E2600);
        c.drawPath(sting, paint);
        // Garras
        for (int side = -1; side <= 1; side += 2) {
            curve(c, cx + side * 14 * u, cy + 2 * u,
                cx + side * 34 * u, cy - 2 * u,
                cx + side * 36 * u, cy - 16 * u, 6.5f * u, 0xFFEF6C00);
            circle(c, cx + side * 36 * u, cy - 20 * u, 10.5f * u, 0xFFF57C00);
            oval(c, cx + side * 40 * u, cy - 27 * u, 13 * u, 8 * u,
                side * 35, 0xFFFFB74D);
            line(c, cx + side * 14 * u, cy + 20 * u,
                cx + side * 30 * u, cy + 34 * u, 3.4f * u, 0xFFBF5700);
        }
        oval(c, cx, cy + 12 * u, 42 * u, 44 * u, 0, 0xFFFB8C00);
        oval(c, cx, cy + 18 * u, 30 * u, 30 * u, 0, 0xFFFFA726);
        circle(c, cx, cy - 12 * u, 16 * u, 0xFFFF9800);
        face(c, cx, cy - 14 * u, u, 6.6f, 4.4f, 0xFF4E2600);
    }

    private void drawBeetle(Canvas c, float cx, float cy, float u) {
        for (int side = -1; side <= 1; side += 2) {
            line(c, cx + side * 18 * u, cy + 16 * u,
                cx + side * 34 * u, cy + 30 * u, 3.6f * u, 0xFF06303A);
            line(c, cx + side * 21 * u, cy + 2 * u,
                cx + side * 38 * u, cy + 10 * u, 3.6f * u, 0xFF06303A);
            line(c, cx + side * 18 * u, cy - 12 * u,
                cx + side * 34 * u, cy - 12 * u, 3.6f * u, 0xFF06303A);
        }
        // Chifre
        curve(c, cx, cy - 30 * u, cx + 2 * u, cy - 44 * u,
            cx + 12 * u, cy - 46 * u, 5f * u, 0xFF06303A);
        circle(c, cx + 13 * u, cy - 46 * u, 3.6f * u, 0xFF06303A);
        // Casco
        oval(c, cx, cy + 8 * u, 54 * u, 58 * u, 0, 0xFF0E7C86);
        oval(c, cx - 13 * u, cy + 8 * u, 25 * u, 54 * u, 0, 0xFF12A5B4);
        oval(c, cx + 13 * u, cy + 8 * u, 25 * u, 54 * u, 0, 0xFF0B6B74);
        line(c, cx, cy - 18 * u, cx, cy + 36 * u, 3f * u, 0xFF06303A);
        oval(c, cx - 15 * u, cy - 8 * u, 16 * u, 24 * u, -18,
            Color.argb(95, 255, 255, 255));
        circle(c, cx - 14 * u, cy + 20 * u, 3.4f * u, 0xFFB2EBF2);
        circle(c, cx + 15 * u, cy + 14 * u, 3.4f * u, 0xFFB2EBF2);
        circle(c, cx, cy - 20 * u, 15 * u, 0xFF0A4A52);
        face(c, cx, cy - 22 * u, u, 6.4f, 4.2f, Color.WHITE);
    }

    private void drawSnail(Canvas c, float cx, float cy, float u) {
        // Corpo
        oval(c, cx + 2 * u, cy + 26 * u, 72 * u, 22 * u, 0, 0xFFFFCC80);
        oval(c, cx + 26 * u, cy + 12 * u, 30 * u, 38 * u, -12, 0xFFFFCC80);
        // Concha com espiral
        circle(c, cx - 14 * u, cy + 2 * u, 30 * u, 0xFFEC407A);
        circle(c, cx - 14 * u, cy + 2 * u, 22 * u, 0xFFF06292);
        circle(c, cx - 14 * u, cy + 2 * u, 14.5f * u, 0xFFF48FB1);
        circle(c, cx - 14 * u, cy + 2 * u, 7.5f * u, 0xFFF8BBD0);
        oval(c, cx - 26 * u, cy - 16 * u, 22 * u, 12 * u, -28,
            Color.argb(90, 255, 255, 255));
        // Olhos nas anteninhas
        for (int side = -1; side <= 1; side += 2) {
            curve(c, cx + (26 + side * 5) * u, cy - 4 * u,
                cx + (28 + side * 9) * u, cy - 20 * u,
                cx + (27 + side * 11) * u, cy - 28 * u, 3f * u, 0xFFFFB74D);
            circle(c, cx + (27 + side * 11) * u, cy - 30 * u, 6.4f * u,
                Color.WHITE);
            circle(c, cx + (27 + side * 11) * u, cy - 29 * u, 3.2f * u,
                0xFF263238);
            circle(c, cx + (25.6f + side * 11) * u, cy - 31.4f * u,
                1.2f * u, Color.WHITE);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.7f * u);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(0xFF6D4C00);
        c.drawArc(new RectF(cx + 20 * u, cy + 2 * u,
            cx + 32 * u, cy + 12 * u), 18, 144, false, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(105, 255, 120, 140));
        c.drawOval(new RectF(cx + 15 * u, cy + 5 * u,
            cx + 21 * u, cy + 9.5f * u), paint);
    }
}
