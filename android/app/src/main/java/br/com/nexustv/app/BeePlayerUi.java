package br.com.nexustv.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Aparencia do player igual ao player da casa (foto de referencia do
 * Fernando): topo com Voltar em pilula escura de seta amarela, capinha
 * do filme ao lado do titulo; centro com playzao amarelo de halo
 * quando pausado; barra de progresso amarela de ponta a ponta; embaixo
 * play redondo amarelo, tempo e botoes quadrados de icone na
 * direita. Todas as funcoes moram nesses botoes: anterior/proximo,
 * formato, velocidade, audio, legenda CC, sono e motor VLC.
 * Usado pelos dois motores pra nao mudar de cara ao trocar.
 */
public class BeePlayerUi {
    public interface Listener {
        void onAction(String action);
        void onSeekFraction(float fraction);
    }

    private static final ConcurrentHashMap<String, Bitmap> POSTER_CACHE =
        new ConcurrentHashMap<>();

    private final Context context;
    private final int accent;
    private final int accent2;
    private final Listener listener;
    private final FrameLayout root;
    private final LinearLayout topBar;
    private final LinearLayout bottomPanel;
    private final TextView titleView;
    private final TextView engineView;
    private final ImageView posterView;
    private final TextView timeView;
    private SeekBar seekBar;
    private final Button playButton;
    private final FrameLayout centerWrap;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean playing = false;
    private LinearLayout panelBox;
    private TextView panelTitle;
    private LinearLayout panelContent;
    private View brightnessView;
    private boolean seeking = false;
    private boolean liveMode = false;
    private View seekBackButton;
    private View seekFwdButton;
    private Button skipIntroButton;
    private boolean skipIntroFocusDone = false;
    private long lastPositionMs = -1;
    private long durationMs = 0;
    private TextView seekHint;
    private static final int SEEK_BAR_ID = 9101;
    private static final int PLAY_BUTTON_ID = 9102;

    private final Runnable seekConfirm;

    private final Runnable autoHide = () -> {
        if (playing && !seeking && !isPanelVisible()) setOverlayVisible(false);
    };

    public BeePlayerUi(Context context, Listener listener, boolean showVlc, boolean showQueue,
                       int accent, int accent2) {
        this.context = context;
        this.accent = accent;
        this.accent2 = accent2;
        this.listener = listener;
        this.seekConfirm = () -> {
            seeking = false;
            if (seekBar != null) listener.onSeekFraction(seekBar.getProgress() / 1000f);
            poke();
        };
        root = new FrameLayout(context);
        root.setFocusable(false);
        root.setFocusableInTouchMode(false);
        brightnessView = new View(context);
        brightnessView.setBackgroundColor(Color.TRANSPARENT);
        brightnessView.setFocusable(false);
        root.addView(brightnessView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // ---- Topo: capa + titulo + selo do motor (voltar e no controle) ----
        topBar = new LinearLayout(context);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setFocusable(false);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(18), dp(14), dp(18), dp(36));
        topBar.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xD9000000, 0x00000000}));

        posterView = new ImageView(context);
        posterView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable posterBg = new GradientDrawable();
        posterBg.setColor(0xFF222222);
        posterBg.setCornerRadius(dp(10));
        posterView.setBackground(posterBg);
        posterView.setClipToOutline(true);
        posterView.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(8));
            }
        });
        posterView.setVisibility(View.GONE);
        LinearLayout.LayoutParams posterParams =
            new LinearLayout.LayoutParams(dp(42), dp(58));
        posterParams.setMargins(0, 0, 0, 0);
        topBar.addView(posterView, posterParams);

        titleView = new TextView(context);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(18);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setShadowLayer(3, 0, 1, Color.BLACK);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.setMargins(dp(14), 0, dp(14), 0);
        topBar.addView(titleView, titleParams);

        engineView = new TextView(context);
        engineView.setTextColor(accent2);
        engineView.setTextSize(12);
        engineView.setTypeface(Typeface.DEFAULT_BOLD);
        engineView.setPadding(dp(12), dp(5), dp(12), dp(5));
        GradientDrawable engineBg = new GradientDrawable();
        engineBg.setColor(0x66000000);
        engineBg.setCornerRadius(dp(99));
        engineBg.setStroke(dp(1), alphaOf(accent, 0x55));
        engineView.setBackground(engineBg);
        engineView.setVisibility(View.GONE);
        topBar.addView(engineView);
        root.addView(topBar, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        // ---- Playzao central amarelo com halo (pausado) ----
        centerWrap = new FrameLayout(context);
        View halo = new View(context);
        GradientDrawable haloBg = new GradientDrawable();
        haloBg.setShape(GradientDrawable.OVAL);
        haloBg.setColor(alphaOf(accent, 0x40));
        halo.setBackground(haloBg);
        centerWrap.addView(halo, new FrameLayout.LayoutParams(dp(118), dp(118)));
        Button centerButton = new Button(context);
        centerButton.setText("▶");
        centerButton.setTextSize(34);
        centerButton.setTextColor(0xFF111111);
        centerButton.setPadding(dp(6), 0, 0, 0);
        centerButton.setFocusable(true);
        GradientDrawable centerBg = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{accent2, accent});
        centerBg.setShape(GradientDrawable.OVAL);
        centerButton.setBackground(centerBg);
        centerButton.setOnClickListener(v -> listener.onAction("playpause"));
        FrameLayout.LayoutParams centerBtnParams =
            new FrameLayout.LayoutParams(dp(92), dp(92));
        centerBtnParams.gravity = Gravity.CENTER;
        centerWrap.addView(centerButton, centerBtnParams);
        centerWrap.setVisibility(View.GONE);
        FrameLayout.LayoutParams centerParams =
            new FrameLayout.LayoutParams(dp(118), dp(118));
        centerParams.gravity = Gravity.CENTER;
        root.addView(centerWrap, centerParams);

        // ---- Painel inferior ----
        bottomPanel = new LinearLayout(context);
        bottomPanel.setOrientation(LinearLayout.VERTICAL);
        bottomPanel.setFocusable(false);
        bottomPanel.setPadding(dp(18), dp(42), dp(18), dp(14));
        bottomPanel.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.BOTTOM_TOP,
            new int[]{0xF2000000, 0x00000000}));

        seekHint = new TextView(context);
        seekHint.setText("← →  passar o vídeo    •    OK confirma    •    ↓ volta pros botões");
        seekHint.setTextColor(accent2);
        seekHint.setTextSize(13);
        seekHint.setTypeface(Typeface.DEFAULT_BOLD);
        seekHint.setGravity(Gravity.CENTER);
        seekHint.setVisibility(View.INVISIBLE);
        bottomPanel.addView(seekHint, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT));

        seekBar = buildSeekBar();
        bottomPanel.addView(seekBar, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, 0);

        playButton = new Button(context);
        playButton.setId(PLAY_BUTTON_ID);
        playButton.setNextFocusUpId(SEEK_BAR_ID);
        playButton.setText("❚❚");
        playButton.setTextSize(17);
        playButton.setTextColor(0xFF111111);
        playButton.setFocusable(true);
        playButton.setPadding(0, 0, 0, 0);
        GradientDrawable playBg = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{accent, BeeTheme.blend(accent, 0.28)});
        playBg.setShape(GradientDrawable.OVAL);
        StateListDrawable playStates = new StateListDrawable();
        GradientDrawable playFocused = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{accent2, accent2});
        playFocused.setShape(GradientDrawable.OVAL);
        playFocused.setStroke(dp(3), Color.WHITE);
        playStates.addState(new int[]{android.R.attr.state_focused}, playFocused);
        playStates.addState(new int[]{}, playBg);
        playButton.setBackground(playStates);
        playButton.setOnFocusChangeListener((v, hasFocus) -> { if (hasFocus) poke(); });
        playButton.setOnClickListener(v -> { poke(); listener.onAction("playpause"); });
        row.addView(playButton, new LinearLayout.LayoutParams(dp(54), dp(54)));

        timeView = new TextView(context);
        timeView.setText("0:00 / 0:00");
        timeView.setTextColor(Color.WHITE);
        timeView.setTextSize(15);
        timeView.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        timeParams.setMargins(dp(16), 0, dp(18), 0);
        row.addView(timeView, timeParams);

        LinearLayout buttonsRow = new LinearLayout(context);
        buttonsRow.setOrientation(LinearLayout.HORIZONTAL);
        buttonsRow.setGravity(Gravity.CENTER_VERTICAL);
        seekBackButton = iconButton(null, "-10s", "Voltar 10s", "back10");
        buttonsRow.addView(seekBackButton);
        seekFwdButton = iconButton(null, "+10s", "Avançar 10s", "fwd10");
        buttonsRow.addView(seekFwdButton);
        if (showQueue) {
            buttonsRow.addView(iconButton(R.drawable.ic_prev, null, "Anterior", "prev"));
            buttonsRow.addView(iconButton(R.drawable.ic_next, null, "Próximo ep.", "next"));
        }
        buttonsRow.addView(iconButton(R.drawable.ic_quality, null, "Qualidade", "quality"));
        buttonsRow.addView(iconButton(R.drawable.ic_aspect, null, "Formato", "aspect"));
        buttonsRow.addView(iconButton(R.drawable.ic_sliders, null, "Imagem", "image"));
        buttonsRow.addView(iconButton(R.drawable.ic_speaker, null, "Som", "sound"));
        buttonsRow.addView(iconButton(null, "CC", "Legenda", "subtitle"));
        buttonsRow.addView(iconButton(R.drawable.ic_cast, null, "Transmitir", "cast"));
        buttonsRow.addView(iconButton(null, "1x", "Velocidade", "speed"));
        buttonsRow.addView(iconButton(R.drawable.ic_moon, null, "Sono", "sleep"));
        if (showVlc) buttonsRow.addView(iconButton(null, "VLC", "Motor VLC", "vlc"));
        android.widget.HorizontalScrollView buttonsScroll =
            new android.widget.HorizontalScrollView(context);
        buttonsScroll.setHorizontalScrollBarEnabled(false);
        buttonsScroll.setFocusable(false);
        buttonsScroll.addView(buttonsRow);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        scrollParams.setMargins(dp(14), 0, 0, 0);
        row.addView(buttonsScroll, scrollParams);
        bottomPanel.addView(row);

        FrameLayout.LayoutParams bottomParams = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        bottomParams.gravity = Gravity.BOTTOM;
        root.addView(bottomPanel, bottomParams);

        // ---- Pular abertura: aparece no comeco do episodio/filme ----
        skipIntroButton = new Button(context);
        skipIntroButton.setText("PULAR ABERTURA  ⏩");
        skipIntroButton.setTextSize(16);
        skipIntroButton.setTypeface(Typeface.DEFAULT_BOLD);
        skipIntroButton.setTextColor(Color.WHITE);
        skipIntroButton.setFocusable(true);
        skipIntroButton.setPadding(dp(22), dp(10), dp(22), dp(10));
        GradientDrawable skipBg = new GradientDrawable();
        skipBg.setColor(0xCC111111);
        skipBg.setCornerRadius(dp(99));
        skipBg.setStroke(dp(2), Color.WHITE);
        GradientDrawable skipFocused = new GradientDrawable();
        skipFocused.setColor(accent);
        skipFocused.setCornerRadius(dp(99));
        skipFocused.setStroke(dp(3), Color.WHITE);
        StateListDrawable skipStates = new StateListDrawable();
        skipStates.addState(new int[]{android.R.attr.state_focused}, skipFocused);
        skipStates.addState(new int[]{}, skipBg);
        skipIntroButton.setBackground(skipStates);
        skipIntroButton.setOnFocusChangeListener((v, hasFocus) ->
            skipIntroButton.setTextColor(hasFocus ? 0xFF111111 : Color.WHITE));
        skipIntroButton.setOnClickListener(v -> {
            skipIntroButton.setVisibility(View.GONE);
            listener.onAction("skipintro");
            poke();
        });
        skipIntroButton.setVisibility(View.GONE);
        FrameLayout.LayoutParams skipParams = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
        skipParams.gravity = Gravity.BOTTOM | Gravity.END;
        skipParams.setMargins(0, 0, dp(36), dp(150));
        root.addView(skipIntroButton, skipParams);

        root.setOnClickListener(v -> {
            if (isVisible()) {
                if (playing) setOverlayVisible(false);
            } else {
                show();
            }
        });
    }

    public View root() { return root; }

    private static int alphaOf(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Cartao escuro na direita, igual aos paineis das fotos. */
    private View panelOpener;

    public void showPanel(String title, View content) {
        View focused = root.findFocus();
        if (focused != null && (panelBox == null
                || panelBox.getVisibility() != View.VISIBLE)) {
            panelOpener = focused;
        }
        if (panelBox == null) {
            panelBox = new LinearLayout(context);
            panelBox.setOrientation(LinearLayout.VERTICAL);
            panelBox.setPadding(dp(18), dp(13), dp(18), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xF2111111);
            bg.setCornerRadius(dp(18));
            bg.setStroke(dp(1), Color.argb(140, Color.red(accent), Color.green(accent), Color.blue(accent)));
            panelBox.setBackground(bg);
            panelTitle = new TextView(context);
            panelTitle.setTextColor(accent);
            panelTitle.setTextSize(18);
            panelTitle.setTypeface(Typeface.DEFAULT_BOLD);
            panelBox.addView(panelTitle);
            android.widget.ScrollView scroll = new android.widget.ScrollView(context);
            scroll.setVerticalScrollBarEnabled(true);
            scroll.setScrollbarFadingEnabled(true);
            scroll.setFocusable(false);
            panelContent = new LinearLayout(context);
            panelContent.setOrientation(LinearLayout.VERTICAL);
            panelContent.setPadding(0, dp(10), 0, 0);
            scroll.addView(panelContent);
            panelBox.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            int width = Math.min(dp(580),
                Math.round(context.getResources().getDisplayMetrics().widthPixels * 0.52f));
            FrameLayout.LayoutParams panelParams =
                new FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.MATCH_PARENT);
            panelParams.gravity = Gravity.END;
            panelParams.setMargins(0, dp(22), dp(18), dp(92));
            root.addView(panelBox, panelParams);
        }
        panelTitle.setText(title);
        panelContent.removeAllViews();
        panelContent.addView(content);
        panelBox.setVisibility(View.VISIBLE);
        setOverlayVisible(true);
        handler.removeCallbacks(autoHide);
        panelBox.post(() -> {
            View first = firstFocusable(panelContent);
            if (first != null) first.requestFocus();
        });
    }

    private View firstFocusable(View view) {
        if (view.isFocusable() && view.getVisibility() == View.VISIBLE) return view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = firstFocusable(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    public boolean isPanelVisible() {
        return panelBox != null && panelBox.getVisibility() == View.VISIBLE;
    }

    public void hidePanel() {
        if (panelBox != null) panelBox.setVisibility(View.GONE);
        poke();
        if (panelOpener != null && panelOpener.isShown()) {
            panelOpener.requestFocus();
        } else {
            focusFirst();
        }
    }

    /** Brilho por camada (motor VLC, que nao tem ajuste de imagem). */
    public void setBrightnessOverlay(int percent) {
        if (percent >= 100) {
            int alpha = Math.min(90, (percent - 100) * 2);
            brightnessView.setBackgroundColor(Color.argb(alpha, 255, 255, 255));
        } else {
            int alpha = Math.min(180, (100 - percent) * 3);
            brightnessView.setBackgroundColor(Color.argb(alpha, 0, 0, 0));
        }
    }

    public void setTitle(String title) {
        titleView.setText(title != null ? title : "");
    }

    public void setEngine(String label) {
        if (label == null || label.isEmpty()) {
            engineView.setVisibility(View.GONE);
        } else {
            engineView.setText(label);
            engineView.setVisibility(View.VISIBLE);
        }
    }

    public void setPoster(String url) {
        if (url == null || url.isEmpty()) {
            posterView.setVisibility(View.GONE);
            return;
        }
        Bitmap cached = POSTER_CACHE.get(url);
        if (cached != null) {
            posterView.setImageBitmap(cached);
            posterView.setVisibility(View.VISIBLE);
            return;
        }
        new Thread(() -> {
            try {
                String fetch = url;
                if (fetch.contains("image.tmdb.org")) {
                    fetch = fetch.replace("/original/", "/w185/")
                        .replace("/w500/", "/w185/").replace("/w780/", "/w185/");
                }
                HttpURLConnection conn = (HttpURLConnection) new URL(fetch).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "BUMBLEE BEE TV (Android)");
                try (InputStream in = conn.getInputStream()) {
                    Bitmap bitmap = BitmapFactory.decodeStream(in);
                    if (bitmap != null) {
                        POSTER_CACHE.put(url, bitmap);
                        handler.post(() -> {
                            posterView.setImageBitmap(bitmap);
                            posterView.setVisibility(View.VISIBLE);
                        });
                    }
                }
            } catch (Exception ignored) {}
        }).start();
    }

    public void setPlaying(boolean isPlaying) {
        playing = isPlaying;
        playButton.setText(isPlaying ? "❚❚" : "▶");
        centerWrap.setVisibility(isPlaying ? View.GONE : View.VISIBLE);
        if (isPlaying) {
            poke();
        } else {
            handler.removeCallbacks(autoHide);
            setOverlayVisible(true);
        }
    }

    /** Ao vivo nao tem linha do tempo: sem barra, sem -10s/+10s, sem
     *  contador de minutos (o VLC inventa uma duracao falsa de ~1 min
     *  em canal ao vivo e a barra enchia e passava do fim). */
    public void setLiveMode(boolean live) {
        liveMode = live;
        if (!live) return;
        // Logo de canal e larga e transparente: nada de cortar igual poster.
        posterView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        posterView.setPadding(dp(6), dp(4), dp(6), dp(4));
        posterView.setLayoutParams(
            new LinearLayout.LayoutParams(dp(78), dp(46)));
        seekBar.setVisibility(View.GONE);
        seekHint.setVisibility(View.GONE);
        if (seekBackButton != null) seekBackButton.setVisibility(View.GONE);
        if (seekFwdButton != null) seekFwdButton.setVisibility(View.GONE);
        playButton.setNextFocusUpId(View.NO_ID);
        timeView.setText("● AO VIVO");
    }

    public boolean isLiveMode() { return liveMode; }

    public void setProgress(long positionMs, long durationMs) {
        // Novo episodio (posicao voltou pro inicio): libera o foco de novo.
        if (positionMs < 2000
                || (lastPositionMs > 60000 && positionMs < lastPositionMs - 60000)) {
            skipIntroFocusDone = false;
        }
        lastPositionMs = positionMs;
        boolean showSkip = !liveMode && durationMs > 300000
            && positionMs >= 2000 && positionMs < 150000;
        if (skipIntroButton != null) {
            if (showSkip && skipIntroButton.getVisibility() != View.VISIBLE) {
                skipIntroButton.setVisibility(View.VISIBLE);
                if (!skipIntroFocusDone) {
                    skipIntroFocusDone = true;
                    skipIntroButton.post(() -> skipIntroButton.requestFocus());
                }
            } else if (!showSkip
                    && skipIntroButton.getVisibility() == View.VISIBLE) {
                skipIntroButton.setVisibility(View.GONE);
            }
        }
        if (liveMode) {
            timeView.setText("● AO VIVO");
            return;
        }
        this.durationMs = durationMs;
        if (durationMs <= 0) {
            timeView.setText(formatTime(positionMs) + "  •  carregando…");
            seekBar.setEnabled(false);
            seekBar.setProgress(1000);
        } else {
            seekBar.setEnabled(true);
            int step = (int) Math.max(2,
                Math.min(50, Math.round(10000f * 1000f / durationMs)));
            seekBar.setKeyProgressIncrement(step);
            if (!seeking) {
                timeView.setText(formatTime(positionMs) + " / "
                    + formatTime(durationMs));
                seekBar.setProgress((int) Math.min(1000,
                    Math.max(0, positionMs * 1000 / durationMs)));
            }
        }
    }

    public boolean isVisible() {
        return bottomPanel.getVisibility() == View.VISIBLE;
    }

    public void show() {
        setOverlayVisible(true);
        poke();
        // Garante foco num botao de verdade, senao o controle nao anda.
        root.post(() -> {
            if (isVisible() && root.findFocus() == null) focusFirst();
        });
    }

    public void hide() {
        handler.removeCallbacks(autoHide);
        setOverlayVisible(false);
    }

    public void poke() {
        setOverlayVisible(true);
        handler.removeCallbacks(autoHide);
        if (playing) handler.postDelayed(autoHide, 4000);
    }

    public void focusFirst() {
        playButton.post(() -> playButton.requestFocus());
    }

    public void confirmSeekFromBar() {
        handler.removeCallbacks(seekConfirm);
        seeking = false;
        listener.onSeekFraction(seekBar.getProgress() / 1000f);
        poke();
    }

    public boolean seekBarHasFocus() {
        return seekBar.hasFocus();
    }

    private void setOverlayVisible(boolean visible) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        topBar.setVisibility(visibility);
        bottomPanel.setVisibility(visibility);
    }

    /** Botao quadrado de icone com rotulo pequeno, igual a referencia. */
    private LinearLayout iconButton(Integer iconRes, String glyph, String label, String action) {
        LinearLayout button = new LinearLayout(context);
        button.setOrientation(LinearLayout.VERTICAL);
        button.setGravity(Gravity.CENTER);
        button.setFocusable(true);
        button.setClickable(true);
        button.setNextFocusUpId(SEEK_BAR_ID);
        button.setPadding(dp(4), dp(6), dp(4), dp(5));

        GradientDrawable focused = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{accent, BeeTheme.blend(accent, 0.28)});
        focused.setCornerRadius(dp(12));
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(0xE6161616);
        normal.setCornerRadius(dp(12));
        normal.setStroke(dp(1), 0xFF333333);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        button.setBackground(states);

        final ImageView icon;
        final TextView glyphView;
        if (iconRes != null) {
            icon = new ImageView(context);
            icon.setImageResource(iconRes);
            button.addView(icon, new LinearLayout.LayoutParams(dp(23), dp(23)));
            glyphView = null;
        } else {
            glyphView = new TextView(context);
            glyphView.setText(glyph);
            glyphView.setTextColor(Color.WHITE);
            glyphView.setTextSize(glyph != null && glyph.length() > 2 ? 13 : 15);
            glyphView.setTypeface(Typeface.DEFAULT_BOLD);
            glyphView.setGravity(Gravity.CENTER);
            button.addView(glyphView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(23)));
            icon = null;
        }
        TextView labelView = new TextView(context);
        labelView.setText(label);
        labelView.setTextColor(0xFFBBBBBB);
        labelView.setTextSize(9);
        labelView.setSingleLine(true);
        labelView.setGravity(Gravity.CENTER);
        button.addView(labelView);

        button.setOnFocusChangeListener((v, hasFocus) -> {
            if (icon != null) {
                if (hasFocus) icon.setColorFilter(0xFF111111);
                else icon.clearColorFilter();
            }
            if (glyphView != null) {
                glyphView.setTextColor(hasFocus ? 0xFF111111 : Color.WHITE);
            }
            labelView.setTextColor(hasFocus ? 0xFF111111 : 0xFFBBBBBB);
            if (hasFocus) poke();
        });
        button.setOnClickListener(v -> {
            poke();
            listener.onAction(action);
        });
        LinearLayout.LayoutParams params =
            new LinearLayout.LayoutParams(dp(58), dp(54));
        params.setMargins(dp(7), 0, 0, 0);
        button.setLayoutParams(params);
        return button;
    }

    private SeekBar buildSeekBar() {
        SeekBar bar = new SeekBar(context);
        bar.setId(SEEK_BAR_ID);
        bar.setNextFocusDownId(PLAY_BUTTON_ID);
        bar.setMax(1000);
        bar.setFocusable(true);
        bar.setPadding(dp(10), dp(12), dp(10), dp(12));
        styleSeekBar(bar, false);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int value, boolean fromUser) {
                if (fromUser) {
                    seeking = true;
                    if (durationMs > 0) {
                        timeView.setText(formatTime(durationMs * value / 1000)
                            + " / " + formatTime(durationMs));
                    }
                    poke();
                    handler.removeCallbacks(seekConfirm);
                    handler.postDelayed(seekConfirm, 900);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                handler.removeCallbacks(seekConfirm);
                seeking = false;
                listener.onSeekFraction(sb.getProgress() / 1000f);
                poke();
            }
        });
        bar.setOnFocusChangeListener((v, hasFocus) -> {
            styleSeekBar(bar, hasFocus);
            if (seekHint != null) {
                seekHint.setVisibility(hasFocus ? View.VISIBLE : View.INVISIBLE);
            }
            if (hasFocus) poke();
        });
        bar.setKeyProgressIncrement(10);
        return bar;
    }

    private void styleSeekBar(SeekBar bar, boolean focused) {
        GradientDrawable track = new GradientDrawable();
        track.setColor(focused ? 0x66FFFFFF : 0x3DFFFFFF);
        track.setCornerRadius(dp(99));
        track.setSize(0, dp(focused ? 8 : 5));
        GradientDrawable fill = new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{accent, BeeTheme.blend(accent, 0.28)});
        fill.setCornerRadius(dp(99));
        fill.setSize(0, dp(focused ? 8 : 5));
        ClipDrawable progress = new ClipDrawable(fill, Gravity.LEFT, ClipDrawable.HORIZONTAL);
        LayerDrawable layers = new LayerDrawable(
            new android.graphics.drawable.Drawable[]{track, progress});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        bar.setProgressDrawable(layers);

        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(focused ? accent : 0xFF111111);
        thumb.setStroke(dp(focused ? 4 : 4), focused ? Color.WHITE : accent);
        thumb.setSize(dp(focused ? 27 : 19), dp(focused ? 27 : 19));
        bar.setThumb(thumb);
        bar.setSplitTrack(false);
    }

    private String formatTime(long ms) {
        long totalSeconds = Math.max(0, ms / 1000);
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
