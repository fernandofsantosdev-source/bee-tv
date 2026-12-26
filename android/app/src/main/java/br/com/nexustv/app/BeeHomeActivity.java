package br.com.nexustv.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Home 100% nativa do BUMBLEE BEE TV: e a tela que abre o app.
 * Circulos TV/Guia/Filmes/Series, conta com login Xtream/M3U nativo,
 * temas, busca, favoritos, historico, configuracoes e confirmacao de
 * saida. A interface web antiga virou apenas reserva em Configuracoes.
 */
public class BeeHomeActivity extends Activity {
    private int accent;
    private String appliedTheme;
    private int accent2;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView clockView;
    private TextView statusView;
    private TextView liveCount;
    private TextView guideCount;
    private TextView moviesCount;
    private TextView seriesCount;
    private Button updateButton;
    private FrameLayout overlay;
    private LinearLayout overlayPanel;
    private TextView overlayTitle;
    private LinearLayout overlayContent;
    private boolean syncing = false;
    private BeeNativeStore.Snapshot snapshot;
    private android.media.MediaPlayer startupPlayer;
    private Button exitNoButton;
    private Button exitYesButton;

    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            if (clockView != null) {
                SimpleDateFormat fmt = new SimpleDateFormat(
                    "HH:mm:ss\nEEE, dd MMM", new Locale("pt", "BR"));
                clockView.setText(fmt.format(new Date()));
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BeeNativeStore.migrateCatalogEncryption(this);
        BeeCatalogActivity.preload(this);
        // Quem esta assistindo? (estilo Netflix, da pra desligar na tela)
        boolean askProfile = getSharedPreferences("bee-native", MODE_PRIVATE)
            .getBoolean("askProfile", true);
        if (askProfile && savedInstanceState == null
                && !getIntent().getBooleanExtra("profileChosen", false)) {
            startActivity(new android.content.Intent(this, BeeProfileActivity.class));
            overridePendingTransition(0, 0);
            finish();
            return;
        }
        accent = BeeTheme.accent(this);
        accent2 = BeeTheme.accent2(this);
        appliedTheme = BeeTheme.id(this);
        setContentView(buildLayout());
        handler.post(clockTick);
        refreshCounts();
        // Atualizacao via GitHub: confere ao abrir (max. a cada 6h) e
        // avisa na home se houver versao nova publicada.
        handler.postDelayed(() -> BeeUpdater.check(this, false, (info, erro) -> {
            if (info != null && !isFinishing()
                    && (overlay == null
                        || overlay.getVisibility() != View.VISIBLE)) {
                showUpdatePrompt(info);
            }
        }), 4000);
        // Vindo da tela de perfis, a abertura ja tocou la.
        if (savedInstanceState == null
                && !getIntent().getBooleanExtra("profileChosen", false)) {
            playStartupSound();
            showSplash();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Tema trocado (ou perfil trocado): redesenha a home inteira.
        if (appliedTheme != null && !appliedTheme.equals(BeeTheme.id(this))) {
            recreate();
            overridePendingTransition(0, 0);
            return;
        }
        refreshCounts();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(clockTick);
        if (startupPlayer != null) {
            try { startupPlayer.release(); } catch (Exception ignored) {}
            startupPlayer = null;
        }
        super.onDestroy();
    }

    /** Abertura leve: logo entra suave, barrinha anda e a home aparece.
     *  Sem video/Lottie, so transformacao de View (acelerada por hardware). */
    private void showSplash() {
        BeeSplash.show(this, accent, accent2, handler);
    }

    private void playStartupSound() {
        boolean enabled = getSharedPreferences("bee-native", MODE_PRIVATE)
            .getBoolean("startupSound", true);
        if (!enabled) return;
        try {
            startupPlayer = android.media.MediaPlayer.create(this, R.raw.bee_start);
            if (startupPlayer == null) return;
            startupPlayer.setVolume(0.55f, 0.55f);
            startupPlayer.setOnCompletionListener(mp -> {
                try { mp.release(); } catch (Exception ignored) {}
                if (startupPlayer == mp) startupPlayer = null;
            });
            startupPlayer.start();
        } catch (Exception ignored) {}
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, float radius, int stroke, int strokeW) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (strokeW > 0) d.setStroke(dp(strokeW), stroke);
        return d;
    }

    private GradientDrawable accentGradient(float radius) {
        GradientDrawable d = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, BeeTheme.isLight(this) ? new int[]{0xFFFFFFFF, 0xFFF0F0F4} : new int[]{BeeTheme.blend(accent, 0.10), BeeTheme.blend(accent, 0.46)});
        d.setCornerRadius(dp(radius));
        if (BeeTheme.isLight(this)) d.setStroke(dp(3), 0xFF111116);
        return d;
    }

    private TextView text(String value, int color, float size, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(color);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLineSpacing(0, 1.18f);
        return v;
    }

    private String fmt(int n) {
        return String.format(Locale.US, "%,d", n).replace(',', '.');
    }

    private View buildLayout() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(new BeeBackdrop(this));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setPadding(dp(40), dp(24), dp(40), dp(26));

        // Topo: relogio | marca | atualizar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        clockView = text("", BeeTheme.text(this), 19, true);
        clockView.setGravity(Gravity.START);
        top.addView(clockView, new LinearLayout.LayoutParams(
            dp(200), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setGravity(Gravity.CENTER);
        ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setClipToOutline(true);
        logo.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                outline.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        logo.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(14));
        try (InputStream in = getAssets().open("public/logo.png")) {
            logo.setImageBitmap(BitmapFactory.decodeStream(in));
        } catch (Exception ignored) {}
        brand.addView(logo, new LinearLayout.LayoutParams(dp(144), dp(144)));
        LinearLayout brandTexts = new LinearLayout(this);
        brandTexts.setOrientation(LinearLayout.VERTICAL);
        brandTexts.setPadding(dp(14), 0, 0, 0);
        TextView brandTop = text("BUMBLEE", accent2, 15, true);
        brandTop.setLetterSpacing(0.35f);
        brandTexts.addView(brandTop);
        android.text.SpannableString beeTv = new android.text.SpannableString("BEE TV");
        beeTv.setSpan(new android.text.style.ForegroundColorSpan(accent),
            4, 6, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView brandBottom = text("", BeeTheme.text(this), 34, true);
        brandBottom.setText(beeTv);
        brandTexts.addView(brandBottom);
        brand.addView(brandTexts);
        top.addView(brand, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        updateButton = pillButton("↻  ATUALIZAR", v -> refreshContent());
        LinearLayout updateWrap = new LinearLayout(this);
        updateWrap.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        // Trocar de perfil sem fechar o app.
        android.widget.Button profileButton = pillButton(
            "⇄  " + BeeNativeStore.currentProfile(this),
            v -> startActivity(new android.content.Intent(
                this, BeeProfileActivity.class)));
        LinearLayout.LayoutParams profileLp =
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        profileLp.rightMargin = dp(10);
        updateWrap.addView(profileButton, profileLp);
        updateWrap.addView(updateButton);
        top.addView(updateWrap, new LinearLayout.LayoutParams(
            dp(380), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(top);

        statusView = text("Carregando teu conteúdo…", accent2, 13.5f, true);
        statusView.setGravity(Gravity.CENTER);
        statusView.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.setMargins(0, dp(14), 0, 0);
        root.addView(statusView, statusLp);

        // Circulos principais
        LinearLayout circles = new LinearLayout(this);
        circles.setOrientation(LinearLayout.HORIZONTAL);
        circles.setGravity(Gravity.CENTER);
        liveCount = addCircle(circles, "▣", "TV AO VIVO",
            v -> openCatalog("live", "TV AO VIVO"));
        guideCount = addCircle(circles, "☰", "GUIA", v -> openGuide());
        moviesCount = addCircle(circles, "▶", "FILMES",
            v -> openCatalog("movies", "FILMES"));
        seriesCount = addCircle(circles, "▤", "SÉRIES",
            v -> openCatalog("series", "SÉRIES"));
        root.addView(circles, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Cantos inferiores
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.HORIZONTAL);
        left.addView(cornerButton("CONTA", v -> openSection("account")));
        left.addView(cornerButton("TEMAS", v -> openSection("themes")));
        left.addView(cornerButton("BUSCAR", v -> openSection("search")));
        bottom.addView(left, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.HORIZONTAL);
        right.setGravity(Gravity.END);
        right.addView(cornerButton("FAVORITOS",
            v -> openCatalog("favorites", "FAVORITOS")));
        right.addView(cornerButton("HISTÓRICO",
            v -> openCatalog("history", "HISTÓRICO")));
        right.addView(cornerButton("CONFIGURAÇÕES", v -> openSection("settings")));
        bottom.addView(right, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bottom);

        frame.addView(root, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Overlay de paineis (conta/temas/config/busca/sair)
        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.parseColor("#99000000"));
        overlay.setVisibility(View.GONE);
        overlayPanel = new LinearLayout(this);
        overlayPanel.setOrientation(LinearLayout.VERTICAL);
        overlayPanel.setPadding(dp(30), dp(26), dp(30), dp(26));
        GradientDrawable panelBg = new GradientDrawable();
        panelBg.setColor(BeeTheme.isLight(this) ? 0xF2FFFFFF : 0xF2111111);
        panelBg.setCornerRadius(dp(18));
        panelBg.setStroke(dp(1), accent);
        overlayPanel.setBackground(panelBg);
        overlayTitle = text("", BeeTheme.isLight(this) ? BeeTheme.text(this) : accent, 24, true);
        overlayPanel.addView(overlayTitle);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        overlayContent = new LinearLayout(this);
        overlayContent.setOrientation(LinearLayout.VERTICAL);
        overlayContent.setPadding(0, dp(16), 0, 0);
        scroll.addView(overlayContent);
        overlayPanel.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        int panelWidth = Math.min(dp(680),
            Math.round(getResources().getDisplayMetrics().widthPixels * 0.72f));
        int panelHeight = Math.round(
            getResources().getDisplayMetrics().heightPixels * 0.86f);
        FrameLayout.LayoutParams panelParams =
            new FrameLayout.LayoutParams(panelWidth, panelHeight, Gravity.CENTER);
        overlay.addView(overlayPanel, panelParams);
        frame.addView(overlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return frame;
    }

    /** Raios em V na cor do tema + azul, igual a home de referencia. */
    private class RaysView extends View {
        RaysView() { super(BeeHomeActivity.this); }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.FILL);
            android.graphics.RadialGradient glow = new android.graphics.RadialGradient(
                w * 0.5f, h * 0.52f, Math.min(w, h) * 0.62f,
                Color.argb(16, Color.red(accent), Color.green(accent), Color.blue(accent)),
                Color.TRANSPARENT, android.graphics.Shader.TileMode.CLAMP);
            paint.setShader(glow);
            canvas.drawCircle(w * 0.5f, h * 0.52f, Math.min(w, h) * 0.62f, paint);
            paint.setShader(null);
            // Colmeia fraquinha da abelha no fundo
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(1) * 0.7f));
            paint.setColor(Color.argb(4, Color.red(accent),
                Color.green(accent), Color.blue(accent)));
            float r = dp(28);
            float hexW = (float) (Math.sqrt(3) * r);
            android.graphics.Path hex = new android.graphics.Path();
            for (float cy = 0; cy < h + r; cy += r * 1.5f) {
                int row = Math.round(cy / (r * 1.5f));
                for (float cx = (row % 2 == 0 ? 0 : hexW / 2); cx < w + hexW; cx += hexW) {
                    hex.reset();
                    for (int i = 0; i < 6; i++) {
                        double ang = Math.PI / 180 * (60 * i - 30);
                        float x = cx + (float) (r * Math.cos(ang));
                        float y = cy + (float) (r * Math.sin(ang));
                        if (i == 0) hex.moveTo(x, y); else hex.lineTo(x, y);
                    }
                    hex.close();
                    canvas.drawPath(hex, paint);
                }
            }
        }
    }

    private TextView addCircle(LinearLayout parent, String icon, String label,
                               View.OnClickListener click) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setFocusable(true);
        box.setClickable(true);
        int size = Math.min(dp(198),
            Math.round(getResources().getDisplayMetrics().widthPixels / 5.1f));
        box.setBackground(new CircleDrawable(false));
        box.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(10));
        TextView iconView = text(icon, accent, 27, true);
        iconView.setGravity(Gravity.CENTER);
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        disc.setColor(Color.argb(46, Color.red(accent),
            Color.green(accent), Color.blue(accent)));
        disc.setStroke(dp(1), Color.argb(89, Color.red(accent2),
            Color.green(accent2), Color.blue(accent2)));
        iconView.setBackground(disc);
        box.addView(iconView, new LinearLayout.LayoutParams(dp(58), dp(58)));
        TextView labelView = text(label, BeeTheme.text(this), 17, true);
        labelView.setGravity(Gravity.CENTER);
        labelView.setLetterSpacing(0.08f);
        labelView.setPadding(0, dp(10), 0, 0);
        box.addView(labelView);
        TextView countView = text("…", accent2, 13.5f, true);
        countView.setGravity(Gravity.CENTER);
        countView.setPadding(dp(11), dp(2), dp(11), dp(3));
        countView.setBackground(rounded(
            Color.argb(36, Color.red(accent), Color.green(accent), Color.blue(accent)),
            99, Color.argb(77, Color.red(accent2),
                Color.green(accent2), Color.blue(accent2)), 1));
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        countLp.gravity = Gravity.CENTER_HORIZONTAL;
        countLp.topMargin = dp(7);
        box.addView(countView, countLp);
        box.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                box.setBackground(new CircleDrawable(true));
                box.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(22));
                box.setScaleX(1.06f);
                box.setScaleY(1.06f);
                GradientDrawable discF = new GradientDrawable();
                discF.setShape(GradientDrawable.OVAL);
                discF.setColor(Color.argb(64, Color.red(accent),
                    Color.green(accent), Color.blue(accent)));
                discF.setStroke(dp(1), accent);
                iconView.setBackground(discF);
                iconView.setTextColor(accent2);
                labelView.setTextColor(BeeTheme.text(this));
                countView.setBackground(rounded(
                    BeeTheme.isLight(this) ? 0xFF111116 : BeeTheme.shade(accent, 64),
                    99, accent, 1));
                countView.setTextColor(BeeTheme.text(this));
            } else {
                box.setBackground(new CircleDrawable(false));
                box.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(10));
                box.setScaleX(1f);
                box.setScaleY(1f);
                iconView.setBackground(disc);
                iconView.setTextColor(accent);
                labelView.setTextColor(BeeTheme.text(this));
                countView.setBackground(rounded(
                    Color.argb(36, Color.red(accent),
                        Color.green(accent), Color.blue(accent)),
                    99, Color.argb(77, Color.red(accent2),
                        Color.green(accent2), Color.blue(accent2)), 1));
                countView.setTextColor(accent2);
            }
        });
        box.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMargins(dp(13), 0, dp(13), 0);
        parent.addView(box, lp);
        if (parent.getChildCount() == 1) box.post(box::requestFocus);
        return countView;
    }

    /** Circulo da home: vidro tingido pelo tema, anel com brilho e
     *  anel interno quando focado. Nada de neon chapado. */
    private class CircleDrawable extends android.graphics.drawable.Drawable {
        private final boolean focused;
        CircleDrawable(boolean focused) { this.focused = focused; }

        @Override public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float r = Math.min(b.width(), b.height()) / 2f;
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            boolean light = BeeTheme.isLight(BeeHomeActivity.this);
            int[] colors = focused
                ? light ? new int[]{0xFFFFFFFF, 0xFFF0F0F4, 0xFFE2E2E9}
                    : new int[]{BeeTheme.shade(accent, 92),
                        BeeTheme.shade(accent, 44), 0xFF0A0A0C}
                : new int[]{BeeTheme.circleTop(BeeHomeActivity.this),
                    BeeTheme.circleMid(BeeHomeActivity.this),
                    BeeTheme.circleBottom(BeeHomeActivity.this)};
            paint.setShader(new android.graphics.RadialGradient(
                cx - r * 0.32f, cy - r * 0.46f, r * 1.6f, colors,
                new float[]{0f, 0.58f, 1f},
                android.graphics.Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            if (focused) {
                paint.setStrokeWidth(dp(8));
                paint.setColor(Color.argb(44, Color.red(accent),
                    Color.green(accent), Color.blue(accent)));
                canvas.drawCircle(cx, cy, r - dp(4), paint);
            }
            paint.setStrokeWidth(focused ? dp(3) : dp(1.5f));
            paint.setColor(focused ? accent
                : Color.argb(72, Color.red(accent2),
                    Color.green(accent2), Color.blue(accent2)));
            canvas.drawCircle(cx, cy, r - paint.getStrokeWidth() / 2f, paint);
            paint.setStrokeWidth(dp(1));
            paint.setColor(Color.argb(focused ? 90 : 30,
                Color.red(accent2), Color.green(accent2),
                Color.blue(accent2)));
            canvas.drawCircle(cx, cy, r - dp(10), paint);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private Button pillButton(String label, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(13.5f);
        button.setLetterSpacing(0.08f);
        button.setMinWidth(dp(132));
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setAllCaps(false);
        button.setTextColor(BeeTheme.text(this));
        button.setFocusable(true);
        button.setPadding(dp(20), dp(12), dp(20), dp(12));
        button.setBackground(BeeTheme.surfaceGradient(this, 99,
            getResources().getDisplayMetrics().density));
        button.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(6));
        button.setOnFocusChangeListener((v, hasFocus) -> {
            button.setBackground(hasFocus ? accentGradient(99)
                : BeeTheme.surfaceGradient(this, 99,
                    getResources().getDisplayMetrics().density));
            button.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : hasFocus ? dp(14) : dp(6));
            button.setTextColor(hasFocus ? Color.BLACK : BeeTheme.text(this));
        });
        button.setOnClickListener(click);
        return button;
    }

    private Button cornerButton(String label, View.OnClickListener click) {
        Button button = pillButton(label, click);
        // Botoes de canto pequenos, 3 de cada lado e espaco livre no
        // meio, igual a previa aprovada (nada de esticar pela tela).
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setTextSize(12f);
        button.setLetterSpacing(0.06f);
        button.setPadding(dp(15), dp(9), dp(15), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, dp(4), 0);
        button.setLayoutParams(lp);
        return button;
    }

    private Button panelButton(String label, boolean primary,
                               View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(16);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setAllCaps(false);
        button.setFocusable(true);
        button.setPadding(dp(22), dp(13), dp(22), dp(13));
        button.setBackground(primary ? accentGradient(12)
            : rounded(BeeTheme.surface(this), 12, BeeTheme.border(this), 1));
        button.setTextColor(primary ? Color.BLACK : BeeTheme.text(this));
        button.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                GradientDrawable d = primary ? accentGradient(12)
                    : rounded(Color.parseColor("#262626"), 12, accent, 2);
                if (primary) d.setStroke(dp(2), Color.WHITE);
                button.setBackground(d);
            } else {
                button.setBackground(primary ? accentGradient(12)
                    : rounded(BeeTheme.surface(this), 12,
                        BeeTheme.border(this), 1));
            }
        });
        button.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        button.setLayoutParams(lp);
        return button;
    }

    private EditText field(String hint, boolean password) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setHintTextColor(BeeTheme.muted(this));
        input.setTextColor(BeeTheme.text(this));
        input.setTextSize(16);
        input.setSingleLine(true);
        if (password) {
            input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        input.setBackground(rounded(BeeTheme.surface(this), 12,
            BeeTheme.border(this), 1));
        input.setPadding(dp(18), dp(13), dp(18), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        input.setLayoutParams(lp);
        return input;
    }

    private void showOverlay(String title, View content) {
        int panelWidth = Math.min(dp(680),
            Math.round(getResources().getDisplayMetrics().widthPixels * 0.72f));
        int panelHeight = Math.round(
            getResources().getDisplayMetrics().heightPixels * 0.86f);
        overlayPanel.setLayoutParams(new FrameLayout.LayoutParams(
            panelWidth, panelHeight, Gravity.CENTER));
        overlayTitle.setText(title);
        overlayContent.removeAllViews();
        overlayContent.addView(content);
        overlay.setVisibility(View.VISIBLE);
        overlayPanel.post(() -> {
            View first = firstFocusable(overlayContent);
            if (first != null) first.requestFocus();
        });
    }

    private View firstFocusable(View view) {
        if (view.isFocusable() && view.getVisibility() == View.VISIBLE) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = firstFocusable(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private void hideOverlay() {
        overlay.setVisibility(View.GONE);
    }

    private LinearLayout panelBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    // ---------------- Navegacao ----------------
    private void openCatalog(String tab, String title) {
        if (snapshot != null && snapshot.total() == 0
                && !"favorites".equals(tab) && !"history".equals(tab)) {
            Toast.makeText(this,
                "Ainda não tem conteúdo. Entra com tua conta em CONTA.",
                Toast.LENGTH_LONG).show();
            openSection("account");
            return;
        }
        Intent intent = new Intent(this, BeeCatalogActivity.class);
        intent.putExtra("tab", tab);
        intent.putExtra("title", title);
        intent.putExtra("accent", BeeTheme.accentHex(this));
        intent.putExtra("accent2", BeeTheme.accent2Hex(this));
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        overridePendingTransition(0, 0);
    }

    private void openSection(String mode) {
        Intent intent = new Intent(this, BeeSectionActivity.class);
        intent.putExtra("mode", mode);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        overridePendingTransition(0, 0);
    }

    private void openGuide() {
        Intent intent = new Intent(this, BeeGuideActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        overridePendingTransition(0, 0);
    }

    private void openClassic() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra("classic", true);
        startActivity(intent);
    }

    private void refreshCounts() {
        new Thread(() -> {
            BeeNativeStore.Snapshot snap = BeeNativeStore.snapshot(this, false);
            handler.post(() -> {
                snapshot = snap;
                if (!BeeTheme.hasSaved(this) && snap.theme != null
                        && !snap.theme.isEmpty()
                        && !snap.theme.equals(BeeTheme.id(this))) {
                    BeeTheme.save(this, snap.theme);
                    recreate();
                    return;
                }
                liveCount.setText(fmt(snap.live));
                guideCount.setText(snap.live > 0 ? "EPG" : "0");
                moviesCount.setText(fmt(snap.movies));
                seriesCount.setText(fmt(snap.series));
                if (!syncing) {
                    statusView.setText(snap.total() > 0
                        ? fmt(snap.total()) + " itens prontos  •  "
                            + Math.max(snap.sourceCount, snap.sources.size()) + (Math.max(snap.sourceCount, snap.sources.size()) == 1
                                ? " conta conectada" : " contas conectadas")
                            + "  •  Perfil " + BeeNativeStore.currentProfile(BeeHomeActivity.this)
                        : "Nenhuma conta ainda — toca em CONTA pra entrar com Xtream ou M3U.");
                }
            });
        }).start();
    }

    private BeeNativeSync.Progress syncProgress() {
        return new BeeNativeSync.Progress() {
            @Override public void onProgress(String message) {
                handler.post(() -> statusView.setText(message));
            }

            @Override public void onDone(boolean ok, String message,
                                         int live, int movies, int series) {
                syncing = false;
                updateButton.setEnabled(true);
                statusView.setText(message);
                Toast.makeText(BeeHomeActivity.this, message,
                    ok ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
                if (ok) hideOverlay();
                refreshCounts();
                if (ok) BeeCatalogActivity.preload(BeeHomeActivity.this);
            }
        };
    }

    private void refreshContent() {
        if (syncing) return;
        if (snapshot == null || snapshot.sources.isEmpty()) {
            openSection("account");
            return;
        }
        syncing = true;
        updateButton.setEnabled(false);
        statusView.setText("Atualizando conteúdo…");
        BeeNativeSync.refreshAll(this, syncProgress());
    }

    // ---------------- Paineis ----------------
    private void showAccount() {
        LinearLayout box = panelBox();
        if (snapshot == null || snapshot.sources.isEmpty()) {
            box.addView(text("Nenhuma conta conectada ainda. Entra com teu "
                + "painel Xtream/EZServer/FastoCloud ou com uma lista M3U — "
                + "tudo aqui dentro, sem sair do app nativo.",
                Color.parseColor("#E8E8E8"), 15, false));
        } else {
            for (BeeNativeStore.Source source : snapshot.sources) {
                String host = source.url;
                try {
                    host = new URL(source.url.matches("(?i)^https?://.*")
                        ? source.url : "http://" + source.url).getHost();
                } catch (Exception ignored) {}
                String user = source.username == null || source.username.isEmpty()
                    ? "" : "  •  usuário " + mask(source.username);
                TextView row = text("●  " + typeLabel(source.type) + "  •  " + host + user, BeeTheme.text(this), 15, true);
                row.setPadding(dp(16), dp(13), dp(16), dp(13));
                row.setBackground(rounded(BeeTheme.surface(this), 12,
                    BeeTheme.border(this), 1));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(10);
                row.setLayoutParams(lp);
                box.addView(row);
            }
            box.addView(panelButton("Atualizar conteúdo agora", true,
                v -> refreshContent()));
        }
        box.addView(panelButton("Entrar com Xtream / EZServer / FastoCloud", false,
            v -> showXtreamLogin()));
        box.addView(panelButton("Adicionar lista M3U", false, v -> showM3uLogin()));
        box.addView(panelButton("Limpar cache do catálogo e do guia", false, v -> {
            BeeNativeStore.clearCache(this);
            Toast.makeText(this,
                "Cache limpo. Atualiza o conteúdo pra baixar de novo.",
                Toast.LENGTH_LONG).show();
            hideOverlay();
            refreshCounts();
        }));
        box.addView(panelButton("Voltar", false, v -> hideOverlay()));
        showOverlay("Conta", box);
    }

    private String mask(String value) {
        if (value.length() <= 2) return "***";
        return value.substring(0, 2) + "***";
    }

    private String typeLabel(String type) {
        if (type == null) return "Painel";
        String t = type.toLowerCase(Locale.ROOT);
        if (t.contains("m3u")) return "Lista M3U";
        if (t.contains("ez")) return "EZServer";
        if (t.contains("fasto")) return "FastoCloud";
        return "Xtream";
    }

    private void showXtreamLogin() {
        LinearLayout box = panelBox();
        box.addView(text("Servidor pode ser só host:porta, do jeito que o "
            + "painel te passou. Usuário e senha ficam só neste aparelho.",
            Color.parseColor("#BBBBBB"), 14, false));
        EditText server = field("Servidor (ex.: painel.com:8080)", false);
        EditText username = field("Usuário", false);
        EditText password = field("Senha", true);
        LinearLayout.LayoutParams firstLp = (LinearLayout.LayoutParams) server.getLayoutParams();
        firstLp.topMargin = dp(14);
        box.addView(server);
        box.addView(username);
        box.addView(password);
        box.addView(panelButton("Entrar e sincronizar", true, v -> {
            String s = server.getText().toString().trim();
            String u = username.getText().toString().trim();
            String p = password.getText().toString().trim();
            if (s.isEmpty() || u.isEmpty() || p.isEmpty()) {
                Toast.makeText(this, "Preenche servidor, usuário e senha.",
                    Toast.LENGTH_LONG).show();
                return;
            }
            if (syncing) return;
            syncing = true;
            updateButton.setEnabled(false);
            statusView.setText("Conectando no painel…");
            hideOverlay();
            BeeNativeSync.addXtream(this, s, u, p, syncProgress());
        }));
        box.addView(panelButton("Voltar", false, v -> showAccount()));
        showOverlay("Entrar com Xtream", box);
    }

    private void showM3uLogin() {
        LinearLayout box = panelBox();
        box.addView(text("Cola o link completo da lista M3U/M3U8 que teu "
            + "painel te passou.", Color.parseColor("#BBBBBB"), 14, false));
        EditText url = field("Link da lista M3U", false);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) url.getLayoutParams();
        lp.topMargin = dp(14);
        box.addView(url);
        box.addView(panelButton("Adicionar e sincronizar", true, v -> {
            String value = url.getText().toString().trim();
            if (value.isEmpty()) {
                Toast.makeText(this, "Cola o link da lista primeiro.",
                    Toast.LENGTH_LONG).show();
                return;
            }
            if (syncing) return;
            syncing = true;
            updateButton.setEnabled(false);
            statusView.setText("Baixando lista M3U…");
            hideOverlay();
            BeeNativeSync.addM3u(this, value, syncProgress());
        }));
        box.addView(panelButton("Voltar", false, v -> showAccount()));
        showOverlay("Lista M3U", box);
    }

    private void showThemes() {
        LinearLayout box = panelBox();
        box.addView(text("Escolhe a cor do teu app. Muda na hora em tudo: "
            + "home, catálogo, guia, detalhes e player.",
            Color.parseColor("#BBBBBB"), 14, false));
        for (String[] theme : BeeTheme.THEMES) {
            boolean selected = theme[0].equals(BeeTheme.id(this));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setFocusable(true);
            row.setClickable(true);
            row.setPadding(dp(18), dp(14), dp(18), dp(14));
            row.setBackground(selected ? accentGradient(14)
                : rounded(BeeTheme.surface(this), 14,
                    BeeTheme.border(this), 1));
            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(Color.parseColor(theme[2]));
            dot.setBackground(dotBg);
            row.addView(dot, new LinearLayout.LayoutParams(dp(30), dp(30)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(16), 0, 0, 0);
            TextView name = text(theme[1] + (selected ? "  ✓" : ""),
                selected ? Color.BLACK : BeeTheme.text(this), 17, true);
            texts.addView(name);
            texts.addView(text(theme[4],
                selected ? Color.parseColor("#333333")
                    : BeeTheme.muted(this), 13, false));
            row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus && !selected) {
                    row.setBackground(rounded(Color.parseColor("#262626"), 14, accent, 2));
                } else if (!selected) {
                    row.setBackground(rounded(BeeTheme.surface(this), 14,
                        BeeTheme.border(this), 1));
                }
            });
            row.setOnClickListener(v -> {
                BeeTheme.save(this, theme[0]);
                Toast.makeText(this, "Tema " + theme[1] + " aplicado.",
                    Toast.LENGTH_SHORT).show();
                recreate();
            });
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(10);
            row.setLayoutParams(rowLp);
            box.addView(row);
        }
        showOverlay("Temas", box);
    }

    private void showSearch() {
        LinearLayout box = panelBox();
        EditText queryInput = field("Nome do canal, filme ou série…", false);
        box.addView(queryInput);
        box.addView(panelButton("Buscar em tudo", true, v -> {
            String value = queryInput.getText().toString().trim();
            hideOverlay();
            Intent intent = new Intent(this, BeeCatalogActivity.class);
            intent.putExtra("tab", "search");
            intent.putExtra("title", "BUSCAR");
            intent.putExtra("query", value);
            intent.putExtra("accent", BeeTheme.accentHex(this));
            intent.putExtra("accent2", BeeTheme.accent2Hex(this));
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(intent);
            overridePendingTransition(0, 0);
        }));
        box.addView(panelButton("Voltar", false, v -> hideOverlay()));
        showOverlay("Buscar", box);
    }

    private void showSettings() {
        LinearLayout box = panelBox();
        box.addView(panelButton("Atualizar conteúdo", true, v -> {
            hideOverlay();
            refreshContent();
        }));
        box.addView(panelButton("Atualizar app pelo GitHub (versão "
            + BeeUpdater.currentVersionName(this) + ")", false, v -> {
            hideOverlay();
            Toast.makeText(this, "Procurando atualização no GitHub…",
                Toast.LENGTH_SHORT).show();
            BeeUpdater.check(this, true, (info, erro) -> {
                if (info != null) {
                    showUpdatePrompt(info);
                } else if (erro != null) {
                    Toast.makeText(this,
                        "Não consegui conferir agora: " + erro,
                        Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this,
                        "Você já está na versão mais nova ("
                            + BeeUpdater.currentVersionName(this) + ").",
                        Toast.LENGTH_LONG).show();
                }
            });
        }));
        box.addView(panelButton("Temas", false, v -> showThemes()));
        box.addView(panelButton("Conta e login", false, v -> showAccount()));
        box.addView(panelButton("Limpar cache do catálogo e do guia", false, v -> {
            BeeNativeStore.clearCache(this);
            Toast.makeText(this, "Cache limpo.", Toast.LENGTH_SHORT).show();
            hideOverlay();
            refreshCounts();
        }));
        boolean soundOn = getSharedPreferences("bee-native", MODE_PRIVATE)
            .getBoolean("startupSound", true);
        box.addView(panelButton(
            "Som de abertura: " + (soundOn ? "ligado" : "desligado"), false, v -> {
                getSharedPreferences("bee-native", MODE_PRIVATE).edit()
                    .putBoolean("startupSound", !soundOn).apply();
                Toast.makeText(this,
                    "Som de abertura " + (!soundOn ? "ligado." : "desligado."),
                    Toast.LENGTH_SHORT).show();
                showSettings();
            }));
        box.addView(panelButton("App clássico (reserva)", false, v -> {
            hideOverlay();
            openClassic();
        }));
        TextView version = text("BUMBLEE BEE TV — app nativo\n"
            + "Qualidade, imagem, som, legendas e transmitir ficam dentro "
            + "do player, nos botões da barra inferior.",
            BeeTheme.muted(this), 13, false);
        version.setPadding(0, dp(12), 0, 0);
        box.addView(version);
        showOverlay("Configurações", box);
    }

    // ---------------- Atualizacao via GitHub ----------------
    private void showUpdatePrompt(BeeUpdater.Info info) {
        LinearLayout box = panelBox();
        TextView msg = text("Saiu uma versão nova do BUMBLEE BEE TV: "
            + info.versionName + " (você está na "
            + BeeUpdater.currentVersionName(this) + ")."
            + (info.notes == null || info.notes.isEmpty()
                ? "" : "\n\n" + info.notes)
            + "\n\nAtualiza por cima, sem perder conta, perfis nem ajustes.",
            BeeTheme.text(this), 16, false);
        msg.setPadding(0, dp(4), 0, dp(18));
        box.addView(msg);
        box.addView(panelButton("Atualizar agora", true,
            v -> startUpdateDownload(info)));
        box.addView(panelButton("Depois", false, v -> {
            BeeUpdater.skipVersion(this, info.versionCode);
            hideOverlay();
        }));
        showOverlay("Atualização disponível", box);
    }

    private void startUpdateDownload(BeeUpdater.Info info) {
        LinearLayout box = panelBox();
        TextView status = text("Baixando a versão " + info.versionName + "…",
            BeeTheme.text(this), 17, true);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(16), 0, dp(16));
        box.addView(status);
        showOverlay("Atualizando o app", box);
        BeeUpdater.download(this, info, new BeeUpdater.DownloadListener() {
            @Override public void onProgress(int percent) {
                status.setText(percent >= 0
                    ? "Baixando a versão " + info.versionName + "… " + percent + "%"
                    : "Baixando a versão " + info.versionName + "…");
            }

            @Override public void onDone(java.io.File apk) {
                hideOverlay();
                if (BeeUpdater.install(BeeHomeActivity.this, apk)) {
                    Toast.makeText(BeeHomeActivity.this,
                        "Confirma a instalação na tela do Android.",
                        Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(BeeHomeActivity.this,
                        "Libera a instalação nessa tela e toca em "
                            + "Configurações → Atualizar app de novo.",
                        Toast.LENGTH_LONG).show();
                }
            }

            @Override public void onError(String message) {
                hideOverlay();
                Toast.makeText(BeeHomeActivity.this,
                    "Não consegui baixar a atualização: " + message,
                    Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showExitConfirm() {
        LinearLayout box = panelBox();
        TextView question = text("Tem certeza que quer sair?", BeeTheme.text(this), 22, true);
        question.setGravity(Gravity.CENTER);
        question.setPadding(0, dp(8), 0, dp(24));
        box.addView(question);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button no = panelButton("Não", true, v -> hideOverlay());
        Button yes = panelButton("Sim, sair", false, v -> finishAffinity());
        exitNoButton = no;
        exitYesButton = yes;
        LinearLayout.LayoutParams noLp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        noLp.rightMargin = dp(7);
        no.setLayoutParams(noLp);
        LinearLayout.LayoutParams yesLp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        yesLp.leftMargin = dp(7);
        yes.setLayoutParams(yesLp);
        actions.addView(no);
        actions.addView(yes);
        box.addView(actions);
        showOverlay("", box);
        FrameLayout.LayoutParams compact = new FrameLayout.LayoutParams(
            Math.min(dp(560), Math.round(
                getResources().getDisplayMetrics().widthPixels * 0.62f)),
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        overlayPanel.setLayoutParams(compact);
        no.post(no::requestFocus);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        // Card aberto: o controle fica DENTRO do card, nao atras dele.
        if (overlay != null && overlay.getVisibility() == View.VISIBLE
                && event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
            int code = event.getKeyCode();
            if (code == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                    || code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (exitNoButton != null && exitYesButton != null) {
                    if (exitNoButton.isFocused()) exitYesButton.requestFocus();
                    else exitNoButton.requestFocus();
                }
                return true;
            }
            if (code == android.view.KeyEvent.KEYCODE_DPAD_UP
                    || code == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (overlay != null && overlay.getVisibility() == View.VISIBLE) {
            hideOverlay();
            return;
        }
        showExitConfirm();
    }
}
