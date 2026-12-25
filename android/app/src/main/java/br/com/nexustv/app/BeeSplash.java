package br.com.nexustv.app;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;

/**
 * Abertura do app: brilho suave do tema, logo entrando com anel
 * girando, nome subindo em partes, barrinha preenchendo e saída suave.
 * Só animação de View (hardware), sem vídeo/Lottie: leve pra TV box.
 * Dura ~2,6s e some sozinha revelando a tela de baixo.
 */
public class BeeSplash {

    private static int dp(Activity a, float v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    private static TextView text(Activity a, String value, int color,
                                 float size, boolean bold) {
        TextView v = new TextView(a);
        v.setText(value);
        v.setTextColor(color);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    /** Fundo: brilho radial suave do tema. */
    private static class BgView extends View {
        private final int accent;
        BgView(Activity a, int accent) {
            super(a);
            this.accent = accent;
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            float d = getResources().getDisplayMetrics().density;
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setShader(new RadialGradient(w * 0.5f, h * 0.46f,
                Math.min(w, h) * 0.68f,
                Color.argb(24, Color.red(accent), Color.green(accent), Color.blue(accent)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawCircle(w * 0.5f, h * 0.46f, Math.min(w, h) * 0.68f, paint);
        }
    }

    /** Arco luminoso girando em volta da logo. */
    private static class ArcView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ArcView(Activity a, int color) {
            super(a);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(a, 4));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(color);
        }

        @Override protected void onDraw(Canvas canvas) {
            float inset = dp((Activity) getContext(), 5);
            RectF rect = new RectF(inset, inset,
                getWidth() - inset, getHeight() - inset);
            canvas.drawArc(rect, -90, 105, false, paint);
        }
    }

    public static void show(Activity activity, int accent, int accent2,
                            Handler handler) {
        FrameLayout splash = new FrameLayout(activity);
        splash.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{BeeTheme.shade(accent, 34), BeeTheme.shade(accent, 13)}));
        splash.setClickable(true);
        splash.setFocusable(false);
        splash.addView(new BgView(activity, accent), new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout center = new LinearLayout(activity);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);

        // Logo com brilho, anel fino e arco girando
        FrameLayout logoWrap = new FrameLayout(activity);
        View glow = new View(activity);
        GradientDrawable glowBg = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{Color.argb(90, Color.red(accent),
                    Color.green(accent), Color.blue(accent)),
                Color.argb(0, Color.red(accent),
                    Color.green(accent), Color.blue(accent))});
        glowBg.setShape(GradientDrawable.OVAL);
        glow.setBackground(glowBg);
        logoWrap.addView(glow, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View ring = new View(activity);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        ringBg.setColor(Color.TRANSPARENT);
        ringBg.setStroke(dp(activity, 1.5f),
            Color.argb(110, Color.red(accent2), Color.green(accent2), Color.blue(accent2)));
        ring.setBackground(ringBg);
        FrameLayout.LayoutParams ringLp = new FrameLayout.LayoutParams(
            dp(activity, 182), dp(activity, 182));
        ringLp.gravity = Gravity.CENTER;
        logoWrap.addView(ring, ringLp);

        ArcView arc = new ArcView(activity, accent2);
        FrameLayout.LayoutParams arcLp = new FrameLayout.LayoutParams(
            dp(activity, 196), dp(activity, 196));
        arcLp.gravity = Gravity.CENTER;
        logoWrap.addView(arc, arcLp);
        ObjectAnimator spin = ObjectAnimator.ofFloat(arc, "rotation", 0f, 360f);
        spin.setDuration(2100);
        spin.setInterpolator(new LinearInterpolator());
        spin.start();

        ImageView logo = new ImageView(activity);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setClipToOutline(true);
        logo.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                outline.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        logo.setElevation(dp(activity, 18));
        try (InputStream in = activity.getAssets().open("public/logo.png")) {
            logo.setImageBitmap(BitmapFactory.decodeStream(in));
        } catch (Exception ignored) {}
        FrameLayout.LayoutParams logoLp = new FrameLayout.LayoutParams(
            dp(activity, 178), dp(activity, 178));
        logoLp.gravity = Gravity.CENTER;
        logoWrap.addView(logo, logoLp);

        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
            dp(activity, 210), dp(activity, 210));
        wrapLp.gravity = Gravity.CENTER_HORIZONTAL;
        center.addView(logoWrap, wrapLp);

        TextView brandTop = text(activity, "BUMBLEE", accent2, 17, true);
        brandTop.setLetterSpacing(0.5f);
        brandTop.setPadding(0, dp(activity, 22), 0, 0);
        center.addView(brandTop);

        android.text.SpannableString beeTv =
            new android.text.SpannableString("BEE TV");
        beeTv.setSpan(new android.text.style.ForegroundColorSpan(accent),
            4, 6, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView brandBottom = text(activity, "", Color.WHITE, 46, true);
        brandBottom.setText(beeTv);
        brandBottom.setLetterSpacing(0.08f);
        center.addView(brandBottom);

        TextView tagline = text(activity, "TEU CINEMA EM CASA",
            Color.parseColor("#C9A7BA"), 12, true);
        tagline.setLetterSpacing(0.34f);
        tagline.setPadding(0, dp(activity, 8), 0, 0);
        center.addView(tagline);

        // Barrinha preenchendo de verdade
        FrameLayout track = new FrameLayout(activity);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setColor(Color.argb(38, 255, 255, 255));
        trackBg.setCornerRadius(dp(activity, 99));
        track.setBackground(trackBg);
        View fill = new View(activity);
        GradientDrawable fillBg = new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT, new int[]{accent2, accent});
        fillBg.setCornerRadius(dp(activity, 99));
        fill.setBackground(fillBg);
        track.addView(fill, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(
            dp(activity, 270), dp(activity, 6));
        trackLp.gravity = Gravity.CENTER_HORIZONTAL;
        trackLp.topMargin = dp(activity, 28);
        center.addView(track, trackLp);

        TextView loading = text(activity, "Carregando teu conteúdo…",
            Color.parseColor("#A8A8A8"), 13, false);
        loading.setPadding(0, dp(activity, 13), 0, 0);
        center.addView(loading);

        splash.addView(center, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER));
        ViewGroup content = activity.findViewById(android.R.id.content);
        content.addView(splash, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Coreografia: logo entra com leve overshoot, nome sobe em partes,
        // barrinha enche e a tela sai suave revelando o app.
        logoWrap.setAlpha(0f);
        logoWrap.setScaleX(0.78f);
        logoWrap.setScaleY(0.78f);
        logoWrap.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(950).setInterpolator(new OvershootInterpolator(1.1f)).start();
        rise(brandTop, 480);
        rise(brandBottom, 700);
        rise(tagline, 980);
        fill.setPivotX(0f);
        fill.setScaleX(0f);
        fill.animate().scaleX(1f).setStartDelay(380).setDuration(1950)
            .setInterpolator(new DecelerateInterpolator()).start();
        loading.setAlpha(0f);
        loading.animate().alpha(1f).setStartDelay(1250).setDuration(420).start();

        handler.postDelayed(() -> {
            spin.cancel();
            splash.animate().alpha(0f).scaleX(1.045f).scaleY(1.045f)
                .setDuration(460).setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (splash.getParent() instanceof ViewGroup) {
                        ((ViewGroup) splash.getParent()).removeView(splash);
                    }
                }).start();
        }, 2620);
    }

    private static void rise(View view, long delay) {
        view.setAlpha(0f);
        view.setTranslationY(20f);
        view.animate().alpha(1f).translationY(0f)
            .setStartDelay(delay).setDuration(640)
            .setInterpolator(new DecelerateInterpolator()).start();
    }
}
