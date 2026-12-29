package br.com.nexustv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import androidx.media3.effect.Brightness;
import androidx.media3.effect.Contrast;
import androidx.media3.effect.GaussianBlur;
import androidx.media3.effect.HslAdjustment;
import androidx.media3.effect.LanczosResample;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Player nativo em tela propria (estilo XCIPTV): o video toca numa
 * Activity Android de verdade, sem WebView por cima. Decodificacao no
 * chip da TV box/celular. Voltar fecha e devolve a posicao pro app;
 * erro devolve o motivo pra interface tentar outro formato/player.
 */
@OptIn(markerClass = UnstableApi.class)
public class BeePlayerActivity extends Activity implements BeePlayerPanels.Host {
    public interface ResultCallback {
        void onResult(long positionMs, long durationMs, boolean ended, String error);
    }

    public static ResultCallback callback;

    private ExoPlayer player;
    private PlayerView playerView;
    private DefaultTrackSelector trackSelector;
    private BeePlayerUi ui;
    private int accent = 0xFFFFC400;
    private int accent2 = 0xFFFFD23F;

    private void readThemeExtras() {
        try {
            String a = getIntent().getStringExtra("accent");
            if (a != null) accent = android.graphics.Color.parseColor(a);
            String b = getIntent().getStringExtra("accent2");
            if (b != null) accent2 = android.graphics.Color.parseColor(b);
        } catch (Exception ignored) {}
    }
    private BeePlayerPanels panels;
    private FrameLayout rootLayout;
    private String imagePreset = "original";
    private final int[] imageValues = {100, 100, 100, 0};
    private String eqPreset = "normal";
    private int aspectIdx = 0;
    private final List<Tracks.Group> subtitleGroups = new ArrayList<>();
    private final List<Integer> subtitleIndexes = new ArrayList<>();
    private Runnable pendingEffects;
    private String currentUrl;
    private String[] copiesLabels;
    private String[] copiesUrls;
    private String channelKey;
    private String currentTitle;
    private boolean isLive = false;
    private int liveRetries = 0;
    private String[] queueUrls;
    private String[] queueKeys;
    private String[] queueTitles;
    private int queueIndex = 0;
    private final float[] speeds = {0.75f, 1f, 1.25f, 1.5f, 2f};
    private int speedIndex = 1;
    private final int[] sleepOptions = {0, 15, 30, 45, 60, 90};
    private int sleepIndex = 0;
    private Runnable sleepRunnable;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean finished = false;
    private boolean everReady = false;
    private int resizeIndex = 0;
    private final int[] resizeModes = {
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        AspectRatioFrameLayout.RESIZE_MODE_FILL,
    };
    private final String[] resizeNames = {"Original", "Preencher tela", "Esticar"};

    // Seek agrupado igual ao VLC: avancar rapido vira um seek so.
    private long pendingSeekTarget = -1;
    private final Runnable applyPendingSeek = () -> {
        if (player == null || pendingSeekTarget < 0 || finished) return;
        long target = pendingSeekTarget;
        pendingSeekTarget = -1;
        android.util.Log.i("BEE_SEEK", "exo apply target=" + target);
        player.seekTo(target);
    };
    private void requestSeek(long targetMs) {
        if (player == null || isLive || finished) return;
        long duration = player.getDuration() == C.TIME_UNSET
            ? 0 : player.getDuration();
        long target = Math.max(0, targetMs);
        if (duration > 3000) target = Math.min(target, duration - 2000);
        pendingSeekTarget = target;
        if (ui != null) { ui.setProgress(target, duration); ui.poke(); }
        handler.removeCallbacks(applyPendingSeek);
        handler.postDelayed(applyPendingSeek, 800);
    }
    private void seekBy(long deltaMs) {
        if (player == null || isLive) return;
        long base = pendingSeekTarget >= 0
            ? pendingSeekTarget : player.getCurrentPosition();
        requestSeek(base + deltaMs);
    }

    private final Runnable watchdog = () -> {
        if (!everReady && !finished) finishWithError("Tempo esgotado ao abrir o video.");
    };
    private final Runnable progressTick = new Runnable() {
        @Override public void run() {
            if (ui != null && player != null) {
                long duration = player.getDuration() == C.TIME_UNSET
                    ? 0 : Math.max(0, player.getDuration());
                ui.setProgress(pendingSeekTarget >= 0 ? pendingSeekTarget
                    : Math.max(0, player.getCurrentPosition()), duration);
            }
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        currentUrl = intent.getStringExtra("url");
        currentTitle = intent.getStringExtra("title");
        isLive = intent.getBooleanExtra("isLive", false);
        copiesLabels = intent.getStringArrayExtra("copiesLabels");
        copiesUrls = intent.getStringArrayExtra("copiesUrls");
        channelKey = intent.getStringExtra("channelKey");
        queueUrls = intent.getStringArrayExtra("queueUrls");
        queueKeys = intent.getStringArrayExtra("queueKeys");
        queueTitles = intent.getStringArrayExtra("queueTitles");
        queueIndex = intent.getIntExtra("queueIndex", 0);
        long startMs = intent.getLongExtra("startMs", 0L);
        String buffer = intent.getStringExtra("buffer");

        FrameLayout root = new FrameLayout(this);
        rootLayout = root;
        root.setBackgroundColor(Color.BLACK);

        trackSelector = new DefaultTrackSelector(this);
        trackSelector.setParameters(trackSelector.buildUponParameters()
            .setPreferredAudioLanguage("pt")
            .setPreferredTextLanguage("pt")
            .build());
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
            .setUserAgent("VLC/3.0.20 LibVLC/3.0.20")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000);
        int maxBuffer = "low".equals(buffer) ? 30000 : "high".equals(buffer) ? 120000 : 60000;
        DefaultLoadControl loadControl = isLive
            ? new DefaultLoadControl.Builder()
                .setBufferDurationsMs(8000, 30000, 1000, 2000)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
            : new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15000, maxBuffer, 2500, 5000)
                .build();
        player = new ExoPlayer.Builder(this)
            .setRenderersFactory(new DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true))
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(new DefaultMediaSourceFactory(http))
            .setLoadControl(loadControl)
            .build();

        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setFocusable(false);
        playerView.setFocusableInTouchMode(false);
        playerView.setKeepScreenOn(true);
        playerView.setPlayer(player);
        if (playerView.getSubtitleView() != null) {
            playerView.getSubtitleView().setApplyEmbeddedStyles(true);
        }
        root.addView(playerView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        readThemeExtras();
        ui = new BeePlayerUi(this, new BeePlayerUi.Listener() {
            @Override public void onAction(String action) { handleUiAction(action); }
            @Override public void onSeekFraction(float fraction) {
                if (player != null && player.getDuration() != C.TIME_UNSET) {
                    requestSeek((long) (player.getDuration() * fraction));
                }
            }
        }, true, queueUrls != null && queueUrls.length > 1, accent, accent2);
        panels = new BeePlayerPanels(this, this, accent, accent2);
        loadPanelPrefs();
        ui.setLiveMode(isLive);
        ui.setTitle(currentTitle);
        ui.setPoster(getIntent().getStringExtra("poster"));
        root.addView(ui.root(), new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(root);
        hideSystemBars();

        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (ui != null) ui.setBuffering(state == Player.STATE_BUFFERING);
                if (state == Player.STATE_READY) {
                    everReady = true;
                    handler.removeCallbacks(watchdog);
                } else if (state == Player.STATE_ENDED) {
                    boolean autoplay = getSharedPreferences("bee-native", MODE_PRIVATE)
                        .getBoolean("autoplayNext", true);
                    if (!autoplay || !advanceQueue(1)) finishWithResult(true, null);
                }
            }
            @Override public void onVideoSizeChanged(
                    androidx.media3.common.VideoSize videoSize) {
                if (aspectIdx != 0) applyAspect();
            }
            @Override public void onIsPlayingChanged(boolean isPlaying) {
                if (ui != null) ui.setPlaying(isPlaying);
            }
            @Override public void onPlayerError(PlaybackException error) {
                android.util.Log.w("BEE_EXO", "live=" + isLive
                    + " code=" + error.errorCode
                    + " cause=" + (error.getCause() != null
                        ? error.getCause().getClass().getSimpleName() : "-"));
                if (isLive && !finished && liveRetries < 3) {
                    liveRetries++;
                    handler.postDelayed(() -> {
                        if (!finished && player != null) {
                            player.prepare();
                            player.setPlayWhenReady(true);
                        }
                    }, 1000);
                    return;
                }
                finishWithError(error.getMessage() != null
                    ? error.getMessage() : "Erro de reproducao (" + error.errorCode + ")");
            }
        });

        if (currentUrl == null || currentUrl.isEmpty()) {
            finishWithError("Endereco do video vazio.");
            return;
        }
        playUrl(currentUrl, startMs);
        handler.post(progressTick);
        ui.show();
        ui.focusFirst();
    }

    private void playUrl(String url, long startMs) {
        currentUrl = url;
        everReady = false;
        handler.removeCallbacks(watchdog);
        handler.postDelayed(watchdog, isLive ? 12000 : 20000);
        MediaItem mediaItem = isLive
            ? new MediaItem.Builder().setUri(Uri.parse(url))
                .setLiveConfiguration(new MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(8000)
                    .setMinOffsetMs(4000)
                    .setMaxOffsetMs(16000)
                    .build())
                .build()
            : MediaItem.fromUri(Uri.parse(url));
        player.setMediaItem(mediaItem, startMs > 0 ? startMs : 0);
        player.prepare();
        player.setPlayWhenReady(true);
        BeeAudioPlugin.attachSession(player.getAudioSessionId());
        if (ui != null) ui.setTitle(currentTitle);
    }

    private void reportEpisode(boolean ended) {
        if (queueKeys == null || queueIndex < 0 || queueIndex >= queueKeys.length
                || queueKeys[queueIndex] == null || player == null) return;
        long pos = Math.max(0, player.getCurrentPosition());
        long dur = player.getDuration() != C.TIME_UNSET
            ? Math.max(0, player.getDuration()) : 0;
        if (pos > 5000 || ended) {
            BeeNativeStore.markEpisode(this, queueKeys[queueIndex],
                ended && dur > 0 ? dur / 1000.0 : pos / 1000.0, dur / 1000.0);
        }
    }

    private boolean advanceQueue(int delta) {
        if (queueUrls == null || queueUrls.length < 2) return false;
        int next = queueIndex + delta;
        if (next < 0 || next >= queueUrls.length) return false;
        reportEpisode(delta > 0 && player != null
            && player.getPlaybackState() == Player.STATE_ENDED);
        queueIndex = next;
        currentTitle = queueTitles != null && next < queueTitles.length
            ? queueTitles[next] : currentTitle;
        playUrl(queueUrls[next], 0);
        Toast.makeText(this, currentTitle, Toast.LENGTH_SHORT).show();
        return true;
    }

    /** Troca pro motor VLC mantendo posicao, fila e callback. */
    private void switchToVlc() {
        if (finished) return;
        finished = true;
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(progressTick);
        if (sleepRunnable != null) handler.removeCallbacks(sleepRunnable);
        handler.removeCallbacks(progressTick);
        if (sleepRunnable != null) handler.removeCallbacks(sleepRunnable);
        long positionMs = player != null ? Math.max(0, player.getCurrentPosition()) : 0;
        ResultCallback cb = callback;
        callback = null;
        BeeVlcActivity.callback = cb;
        Intent intent = new Intent(this, BeeVlcActivity.class);
        intent.putExtra("accent", String.format("#%06X", accent & 0xFFFFFF));
        intent.putExtra("accent2", String.format("#%06X", accent2 & 0xFFFFFF));
        intent.putExtra("url", currentUrl);
        intent.putExtra("isLive", isLive);
        intent.putExtra("title", currentTitle);
        intent.putExtra("startMs", positionMs);
        intent.putExtra("poster", getIntent().getStringExtra("poster"));
        if (queueUrls != null) {
            intent.putExtra("queueUrls", queueUrls);
            intent.putExtra("queueTitles", queueTitles);
            intent.putExtra("queueKeys", queueKeys);
            intent.putExtra("queueIndex", queueIndex);
        }
        Toast.makeText(this, "Trocando pro motor VLC...", Toast.LENGTH_SHORT).show();
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        finish();
        overridePendingTransition(0, 0);
    }

    private void handleUiAction(String action) {
        switch (action) {
            case "back": finishWithResult(false, null); break;
            case "playpause":
                if (player != null) player.setPlayWhenReady(!player.isPlaying());
                break;
            case "back10": seekBy(-10000); break;
            case "fwd10": seekBy(10000); break;
            case "prev": advanceQueue(-1); break;
            case "next": advanceQueue(1); break;
            case "audio": pickTrack(C.TRACK_TYPE_AUDIO); break;
            case "quality": ui.showPanel(qualityTitle(), panels.buildQuality()); break;
            case "image": ui.showPanel("Melhorar imagem", panels.buildImage()); break;
            case "sound": ui.showPanel("Som do aparelho", panels.buildSound()); break;
            case "subtitle": ui.showPanel("Legendas", panels.buildSubtitles()); break;
            case "cast": ui.showPanel("Transmitir pra TV", panels.buildCast()); break;
            case "speed":
                speedIndex = (speedIndex + 1) % speeds.length;
                if (player != null) player.setPlaybackSpeed(speeds[speedIndex]);
                Toast.makeText(this, "Velocidade: " + speeds[speedIndex] + "x",
                    Toast.LENGTH_SHORT).show();
                break;
            case "aspect": ui.showPanel("Formato do vídeo", panels.buildAspect()); break;
            case "sleep": cycleSleep(); break;
            case "vlc": switchToVlc(); break;
            default: break;
        }
    }

    private void cycleResize() {
        resizeIndex = (resizeIndex + 1) % resizeModes.length;
        playerView.setResizeMode(resizeModes[resizeIndex]);
        Toast.makeText(this, "Formato: " + resizeNames[resizeIndex],
            Toast.LENGTH_SHORT).show();
        if (ui != null) ui.poke();
    }

    private void cycleSleep() {
        sleepIndex = (sleepIndex + 1) % sleepOptions.length;
        if (sleepRunnable != null) handler.removeCallbacks(sleepRunnable);
        int minutes = sleepOptions[sleepIndex];
        if (minutes == 0) {
            Toast.makeText(this, "Temporizador de sono desligado.",
                Toast.LENGTH_SHORT).show();
        } else {
            sleepRunnable = () -> finishWithResult(false, null);
            handler.postDelayed(sleepRunnable, minutes * 60L * 1000L);
            Toast.makeText(this, "Sono: fecha o video em " + minutes + " min.",
                Toast.LENGTH_SHORT).show();
        }
        if (ui != null) ui.poke();
    }


    // ---------- Paineis (Qualidade/Formato/Imagem/Som/Legendas/Transmitir) ----------
    private void loadPanelPrefs() {
        SharedPreferences prefs = getSharedPreferences("bee-player", MODE_PRIVATE);
        imagePreset = prefs.getString("imagePreset", "original");
        imageValues[0] = prefs.getInt("brightness", 100);
        imageValues[1] = prefs.getInt("contrast", 100);
        imageValues[2] = prefs.getInt("saturation", 100);
        imageValues[3] = prefs.getInt("sharpness", 0);
        eqPreset = prefs.getString("eqPreset", "normal");
        handler.postDelayed(this::applyImageEffects, 600);
    }

    private void savePanelPrefs() {
        getSharedPreferences("bee-player", MODE_PRIVATE).edit()
            .putString("imagePreset", imagePreset)
            .putInt("brightness", imageValues[0])
            .putInt("contrast", imageValues[1])
            .putInt("saturation", imageValues[2])
            .putInt("sharpness", imageValues[3])
            .putString("eqPreset", eqPreset)
            .apply();
    }

    @Override public String qualityTitle() {
        if (player != null && player.getVideoSize().width > 0) {
            return "Qualidade · agora " + player.getVideoSize().width
                + "×" + player.getVideoSize().height;
        }
        return "Qualidade";
    }

    @Override public String qualityBody() {
        String res = player != null && player.getVideoSize().width > 0
            ? player.getVideoSize().width + "×" + player.getVideoSize().height
            : "resolução do painel";
        if (copiesLabels != null && copiesLabels.length > 1) {
            return "Este canal tem " + copiesLabels.length + " cópias no teu "
                + "painel. Agora tá tocando em " + res + ". Escolhe a cópia "
                + "aqui embaixo — HD costuma ser mais nítido que FHD em box "
                + "720p, SD aguenta internet fraca.";
        }
        return "Teu painel só mandou uma cópia deste título em " + res
            + ", então não tem outra resolução pra trocar — nenhum app consegue "
            + "inventar pixel que o servidor não enviou. Usa a ferramenta de "
            + "imagem aqui embaixo pra deixar mais nítido ou mais suave.";
    }


    @Override public String[] copiesLabels() { return copiesLabels; }

    @Override public int currentCopy() {
        if (copiesUrls == null || currentUrl == null) return 0;
        for (int i = 0; i < copiesUrls.length; i++) {
            if (currentUrl.startsWith(copiesUrls[i])
                    || copiesUrls[i].startsWith(currentUrl)) return i;
        }
        return 0;
    }

    @Override public void switchCopy(int index) {
        if (copiesUrls == null || index < 0 || index >= copiesUrls.length) return;
        if (channelKey != null) {
            getSharedPreferences("bee-native", MODE_PRIVATE).edit()
                .putString("quality-" + channelKey, copiesUrls[index]).apply();
        }
        android.widget.Toast.makeText(this,
            "Qualidade: " + copiesLabels[index], android.widget.Toast.LENGTH_SHORT).show();
        playUrl(copiesUrls[index], isLive ? 0 : Math.max(0, player.getCurrentPosition()));
    }

    @Override public String imagePreset() { return imagePreset; }
    @Override public int[] imageValues() { return imageValues.clone(); }

    @Override
    public void applyImage(String preset, int brightness, int contrast,
                           int saturation, int sharpness) {
        imagePreset = preset;
        imageValues[0] = brightness;
        imageValues[1] = contrast;
        imageValues[2] = saturation;
        imageValues[3] = sharpness;
        savePanelPrefs();
        if (pendingEffects != null) handler.removeCallbacks(pendingEffects);
        pendingEffects = this::applyImageEffects;
        handler.postDelayed(pendingEffects, 250);
    }

    private void applyImageEffects() {
        if (player == null) return;
        try {
            boolean isDefault = imageValues[0] == 100 && imageValues[1] == 100
                && imageValues[2] == 100 && imageValues[3] == 0;
            if (isDefault) {
                player.setVideoEffects(new ArrayList<>());
                return;
            }
            List<androidx.media3.common.Effect> effects = new ArrayList<>();
            boolean upscale = "max".equals(imagePreset)
                || "nitido".equals(imagePreset);
            if (upscale) {
                int dw = Math.min(1920,
                    getResources().getDisplayMetrics().widthPixels);
                int dh = Math.min(1080,
                    getResources().getDisplayMetrics().heightPixels);
                effects.add(LanczosResample.scaleToFit(dw, dh));
            }
            effects.add(new Brightness((imageValues[0] - 100) / 200f));
            float contrastValue = (imageValues[1] - 100) / 150f
                + imageValues[3] / 500f;
            effects.add(new Contrast(Math.max(-0.6f, Math.min(0.6f, contrastValue))));
            effects.add(new HslAdjustment.Builder()
                .adjustSaturation(imageValues[2] - 100).build());
            if ("suave".equals(imagePreset)) effects.add(new GaussianBlur(0.45f));
            try {
                player.setVideoEffects(effects);
            } catch (Throwable upscaleFail) {
                if (!upscale) throw upscaleFail;
                // Box nao aguentou o upscale: mantem cor/contraste sem ele.
                effects.remove(0);
                player.setVideoEffects(effects);
            }
        } catch (Throwable t) {
            try { player.setVideoEffects(new ArrayList<>()); } catch (Throwable ignored) {}
            Toast.makeText(this,
                "Este aparelho não aceitou o ajuste de imagem; voltei ao original.",
                Toast.LENGTH_LONG).show();
        }
    }

    @Override public String[] aspectOptions() {
        return new String[]{"Original", "Preencher tela", "Esticar",
            "16:9", "4:3", "21:9 Cinema"};
    }

    @Override public int aspectIndex() { return aspectIdx; }

    @Override public void setAspectIndex(int index) {
        aspectIdx = index;
        applyAspect();
        Toast.makeText(this, "Formato: " + aspectOptions()[index],
            Toast.LENGTH_SHORT).show();
    }

    private void applyAspect() {
        if (playerView == null) return;
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT));
        float videoAspect = 0f;
        if (player != null && player.getVideoSize().width > 0
                && player.getVideoSize().height > 0) {
            videoAspect = (float) player.getVideoSize().width
                / player.getVideoSize().height;
            float par = player.getVideoSize().pixelWidthHeightRatio;
            if (par > 0f) videoAspect *= par;
        }
        final float va = videoAspect;
        final float sa = (float) getResources().getDisplayMetrics().widthPixels
            / getResources().getDisplayMetrics().heightPixels;
        final int idx = aspectIdx;
        playerView.post(() -> BeeAspect.apply(playerView, idx, va, sa));
    }

    @Override public void pickAudioTrack() { pickTrack(C.TRACK_TYPE_AUDIO); }
    @Override public String eqPreset() { return eqPreset; }
    @Override public double[] eqBands() { return BeeAudioPlugin.currentBands(); }
    @Override public int[] eqExtras() { return BeeAudioPlugin.currentExtras(); }

    @Override
    public void applyEq(String preset, double[] bands, int bass, int surround, int loudness) {
        eqPreset = preset;
        savePanelPrefs();
        BeeAudioPlugin.applyEqNative(bands, bass, surround, loudness);
    }

    @Override public List<String> subtitleOptions() {
        List<String> options = new ArrayList<>();
        options.add("Desligar legenda");
        subtitleGroups.clear();
        subtitleIndexes.clear();
        subtitleGroups.add(null);
        subtitleIndexes.add(-1);
        if (player != null) {
            for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (group.getType() != C.TRACK_TYPE_TEXT) continue;
                for (int i = 0; i < group.length; i++) {
                    Format format = group.getTrackFormat(i);
                    String label = format.label;
                    if (label == null || label.isEmpty()) label = format.language;
                    if (label == null || label.isEmpty()) {
                        label = "Legenda " + options.size();
                    }
                    options.add(label);
                    subtitleGroups.add(group);
                    subtitleIndexes.add(i);
                }
            }
        }
        return options;
    }

    @Override public int subtitleSelected() {
        if (trackSelector.getParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) {
            return 0;
        }
        for (int i = 1; i < subtitleGroups.size(); i++) {
            Tracks.Group group = subtitleGroups.get(i);
            if (group != null && group.isTrackSelected(subtitleIndexes.get(i))) return i;
        }
        return subtitleGroups.size() > 1 ? 1 : 0;
    }

    @Override public void selectSubtitle(int index) {
        DefaultTrackSelector.Parameters.Builder builder =
            trackSelector.buildUponParameters();
        if (index <= 0 || index >= subtitleGroups.size()) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
            builder.setOverrideForType(new TrackSelectionOverride(
                subtitleGroups.get(index).getMediaTrackGroup(),
                subtitleIndexes.get(index)));
        }
        trackSelector.setParameters(builder.build());
        Toast.makeText(this, index <= 0 ? "Legenda desligada." : "Legenda ligada.",
            Toast.LENGTH_SHORT).show();
    }

    @Override public void pickSubtitleFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, 77);
        } catch (Exception e) {
            Toast.makeText(this, "Nenhum gerenciador de arquivos encontrado.",
                Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 77 && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            applySubtitleUri(data.getData(), "Legenda do aparelho carregada.");
        }
    }

    @Override public void loadSubtitleUrl(String url) {
        applySubtitleUri(Uri.parse(url), "Legenda do link carregada.");
    }

    @Override public void autoSubtitle() {
        Toast.makeText(this, "Buscando legenda em português…", Toast.LENGTH_SHORT).show();
        BeeSubtitleSearch.search(this, currentTitle, (file, error) -> {
            if (file != null) {
                applySubtitleUri(Uri.fromFile(file),
                    "Legenda automática encontrada e ligada.");
            } else {
                Toast.makeText(this, error != null ? error
                    : "Nenhuma legenda encontrada.", Toast.LENGTH_LONG).show();
            }
        });
    }

    private void applySubtitleUri(Uri uri, String successMessage) {
        if (player == null || currentUrl == null) return;
        String path = uri.toString().toLowerCase(java.util.Locale.ROOT);
        String mime = path.contains(".vtt") ? MimeTypes.TEXT_VTT
            : MimeTypes.APPLICATION_SUBRIP;
        long position = Math.max(0, player.getCurrentPosition());
        MediaItem.SubtitleConfiguration subtitle =
            new MediaItem.SubtitleConfiguration.Builder(uri)
                .setMimeType(mime)
                .setLanguage("pt")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build();
        MediaItem item = new MediaItem.Builder()
            .setUri(currentUrl)
            .setSubtitleConfigurations(java.util.Collections.singletonList(subtitle))
            .build();
        trackSelector.setParameters(trackSelector.buildUponParameters()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredTextLanguage("pt")
            .build());
        everReady = false;
        handler.removeCallbacks(watchdog);
        handler.postDelayed(watchdog, 20000);
        player.setMediaItem(item, position);
        player.prepare();
        player.setPlayWhenReady(true);
        Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show();
        if (ui != null) ui.hidePanel();
    }

    @Override public void openExternalPlayer() {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(Uri.parse(currentUrl), "video/*");
            intent.putExtra("title", currentTitle);
            startActivity(Intent.createChooser(intent, "Abrir em outro player"));
        } catch (Exception e) {
            Toast.makeText(this, "Nenhum outro player encontrado no aparelho.",
                Toast.LENGTH_LONG).show();
        }
    }

    @Override public void castScreen() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_CAST_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent(
                    android.provider.Settings.ACTION_WIRELESS_SETTINGS));
            } catch (Exception ignored) {
                Toast.makeText(this,
                    "Abre o Smart View / Transmitir nas configurações do aparelho.",
                    Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override public void copyStreamLink() {
        ClipboardManager clipboard =
            (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null && currentUrl != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("stream", currentUrl));
            Toast.makeText(this,
                "Link copiado. Ele leva tua conta junto — não compartilha.",
                Toast.LENGTH_LONG).show();
        }
    }

    private void pickTrack(int trackType) {
        if (player == null) return;
        Tracks tracks = player.getCurrentTracks();
        List<String> labels = new ArrayList<>();
        List<Tracks.Group> groups = new ArrayList<>();
        List<Integer> indexes = new ArrayList<>();
        int checked = -1;
        boolean isText = trackType == C.TRACK_TYPE_TEXT;
        if (isText) {
            labels.add("Desligar legenda");
            groups.add(null);
            indexes.add(-1);
            if (trackSelector.getParameters().disabledTrackTypes
                    .contains(C.TRACK_TYPE_TEXT)) checked = 0;
        }
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != trackType) continue;
            for (int i = 0; i < group.length; i++) {
                Format format = group.getTrackFormat(i);
                String label = format.label;
                if (label == null || label.isEmpty()) label = format.language;
                if (label == null || label.isEmpty()) {
                    label = (isText ? "Legenda " : "Audio ") + (labels.size() + 1);
                }
                if (!isText && format.channelCount > 0) {
                    label = label + " (" + format.channelCount + " canais)";
                }
                if (group.isTrackSelected(i) && checked < 0) checked = labels.size();
                labels.add(label);
                groups.add(group);
                indexes.add(i);
            }
        }
        if (labels.isEmpty() || (isText && labels.size() == 1)) {
            Toast.makeText(this, isText
                    ? "Nenhuma legenda embutida neste video."
                    : "Nenhuma faixa de audio encontrada.",
                Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(isText ? "Legenda" : "Faixa de audio")
            .setSingleChoiceItems(labels.toArray(new String[0]), checked,
                (dialog, which) -> {
                    DefaultTrackSelector.Parameters.Builder builder =
                        trackSelector.buildUponParameters();
                    if (isText && indexes.get(which) < 0) {
                        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
                    } else {
                        if (isText) builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
                        builder.setOverrideForType(new TrackSelectionOverride(
                            groups.get(which).getMediaTrackGroup(), indexes.get(which)));
                    }
                    trackSelector.setParameters(builder.build());
                    dialog.dismiss();
                    if (ui != null) ui.poke();
                })
            .setNegativeButton("Fechar", null)
            .show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || keyCode == KeyEvent.KEYCODE_SPACE) {
            if (player != null) player.setPlayWhenReady(!player.isPlaying());
            if (ui != null) ui.poke();
            return true;
        }
        if (ui != null && !ui.isVisible()) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                seekBy(-10000);
                ui.poke();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                seekBy(10000);
                ui.poke();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                    || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_MENU
                    || keyCode == KeyEvent.KEYCODE_DPAD_UP
                    || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                ui.show();
                ui.focusFirst();
                return true;
            }
        }
        if (ui != null && ui.seekBarHasFocus()
                && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                    || keyCode == KeyEvent.KEYCODE_ENTER)) {
            ui.confirmSeekFromBar();
            return true;
        }
        if (ui != null) ui.poke();
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        finishWithResult(false, null);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (ui != null && ui.isPanelVisible()) {
                    ui.hidePanel();
                    return true;
                }
                finishWithResult(false, null);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    || keyCode == KeyEvent.KEYCODE_SPACE) {
                if (player != null) player.setPlayWhenReady(!player.isPlaying());
                if (ui != null) ui.poke();
                return true;
            }
            if (ui != null && !ui.isVisible()) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    seekBy(-10000);
                    ui.show();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    seekBy(10000);
                    ui.show();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_ENTER
                        || keyCode == KeyEvent.KEYCODE_MENU
                        || keyCode == KeyEvent.KEYCODE_DPAD_UP
                        || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    ui.show();
                    ui.focusFirst();
                    return true;
                }
            }
            if (ui != null) ui.poke();
        }
        return super.dispatchKeyEvent(event);
    }

    private void finishWithError(String error) {
        finishWithResult(false, error);
    }

    private void finishWithResult(boolean ended, String error) {
        if (finished) return;
        finished = true;
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(progressTick);
        handler.removeCallbacks(applyPendingSeek);
        if (sleepRunnable != null) handler.removeCallbacks(sleepRunnable);
        reportEpisode(ended);
        long positionMs = player != null ? Math.max(0, player.getCurrentPosition()) : 0;
        long durationMs = 0;
        if (player != null && player.getDuration() != C.TIME_UNSET) {
            durationMs = Math.max(0, player.getDuration());
        }
        ResultCallback cb = callback;
        callback = null;
        if (cb != null) cb.onResult(positionMs, durationMs, ended, error);
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (player != null) player.setPlayWhenReady(false);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(watchdog);
        if (player != null) {
            player.release();
            player = null;
        }
        // Se a Activity morrer sem passar pelo finish normal, avisa o app.
        if (!finished && callback != null) {
            ResultCallback cb = callback;
            callback = null;
            cb.onResult(0, 0, false, null);
        }
        super.onDestroy();
    }

    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }
}
