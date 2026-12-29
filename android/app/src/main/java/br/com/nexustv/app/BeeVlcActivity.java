package br.com.nexustv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.videolan.libvlc.interfaces.IVLCVout;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;

import java.util.ArrayList;

/**
 * Segundo motor de reproducao: VLC (libVLC) embutido, igual ao XCIPTV.
 * Entra quando o ExoPlayer nao abre o formato (MKV esquisito, DTS/AC3,
 * HEVC 10-bit) ou quando o usuario pede pelo botao "Motor VLC".
 * Devolve posicao/duracao/erro pelo mesmo callback do player principal.
 */
public class BeeVlcActivity extends Activity implements BeePlayerPanels.Host {
    public static BeePlayerActivity.ResultCallback callback;
    // Lista de canais visivel no catalogo, para zap com CH+/CH- e setas.
    public static String[] channelUrls;
    public static String[] channelTitles;
    public static String[] channelLogos;
    public static int channelStartIndex = 0;
    private boolean isLive = false;
    private int channelIndex = 0;

    private LibVLC libVLC;
    private MediaPlayer mediaPlayer;
    private SurfaceView surfaceView;
    private BeePlayerUi ui;
    private BeePlayerPanels panels;
    private String imagePreset = "original";
    private final int[] imageValues = {100, 100, 100, 0};
    private String eqPreset = "normal";
    private final java.util.List<Integer> spuIds = new java.util.ArrayList<>();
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
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable imageRestart;
    private boolean finished = false;
    private boolean everPlaying = false;
    private long lastSeenTime = -1;
    private long stallSince = 0;
    private int reconnects = 0;
    // Seek agrupado: avancar rapido nao dispara um setTime por clique
    // (isso quebrava o decoder HW da box e deixava a tela preta).
    private long pendingSeekTarget = -1;
    private long seekWatchTarget = -1;
    private long seekAppliedAt = 0;
    private long seekWatchLastTime = -1;
    private int seekWatchMovingTicks = 0;
    private int seekRecoveries = 0;
    private boolean forceSoftwareDecoder = false;
    private final Runnable applyPendingSeek = () -> {
        if (mediaPlayer == null || pendingSeekTarget < 0 || finished) return;
        long target = pendingSeekTarget;
        pendingSeekTarget = -1;
        boolean wasPlaying = mediaPlayer.isPlaying();
        // Pausa, pula e volta: o decoder HW da Amlogic perde o relogio
        // de referencia se receber seeks em sequencia tocando.
        if (ui != null) ui.setBuffering(true);
        if (wasPlaying) mediaPlayer.pause();
        mediaPlayer.setTime(target);
        seekWatchTarget = target;
        seekAppliedAt = System.currentTimeMillis();
        seekWatchLastTime = -1;
        seekWatchMovingTicks = 0;
        android.util.Log.i("BEE_SEEK", "apply target=" + target
            + " wasPlaying=" + wasPlaying + " sw=" + forceSoftwareDecoder);
        if (wasPlaying) handler.postDelayed(() -> {
            if (mediaPlayer != null && !finished) mediaPlayer.play();
        }, 350);
    };

    private void requestSeek(long targetMs) {
        if (mediaPlayer == null || isLive || finished) return;
        long length = mediaPlayer.getLength();
        long target = Math.max(0, targetMs);
        if (length > 3000) target = Math.min(target, length - 2000);
        pendingSeekTarget = target;
        seekRecoveries = 0;
        if (ui != null) {
            ui.setProgress(target, Math.max(0, length));
            ui.poke();
        }
        handler.removeCallbacks(applyPendingSeek);
        handler.postDelayed(applyPendingSeek, 800);
    }

    private String[] queueUrls;
    private String[] queueKeys;
    private String[] queueTitles;
    private int queueIndex = 0;
    private String currentUrl;
    private String[] copiesLabels;
    private String[] copiesUrls;
    private String channelKey;
    private String currentTitle;

    private final float[] speeds = {0.75f, 1f, 1.25f, 1.5f, 2f};
    private int speedIndex = 1;
    private final String[] aspects = {null, "16:9", "4:3", "21:9"};
    private final String[] aspectNames = {"Original", "16:9", "4:3", "21:9 Cinema"};
    private int aspectIndex = 0;
    private final int[] sleepOptions = {0, 15, 30, 45, 60, 90};
    private int sleepIndex = 0;
    private Runnable sleepRunnable;

    private final Runnable watchdog = () -> {
        if (!everPlaying && !finished) {
            finishWithResult(false, "O motor VLC tambem nao conseguiu abrir este video.");
        }
    };
    private final Runnable progressTick = new Runnable() {
        @Override public void run() {
            if (ui != null && mediaPlayer != null) {
                long time = Math.max(0, mediaPlayer.getTime());
                long length = Math.max(0, mediaPlayer.getLength());
                ui.setProgress(pendingSeekTarget >= 0 ? pendingSeekTarget : time, length);
                // Vigia pos-seek: se em 7s o tempo nao chegou no alvo e
                // andando, a imagem morreu (tela preta). Recupera
                // reiniciando o fluxo ja no ponto (:start-time, sem
                // seek); na segunda vez, decoder por software.
                if (seekWatchTarget >= 0 && !isLive) {
                    if (time >= seekWatchTarget - 3000
                            && seekWatchLastTime >= 0 && time > seekWatchLastTime) {
                        seekWatchMovingTicks++;
                    } else {
                        seekWatchMovingTicks = 0;
                    }
                    seekWatchLastTime = time;
                    if (seekWatchMovingTicks >= 2) {
                        android.util.Log.i("BEE_SEEK", "ok time=" + time);
                        seekWatchTarget = -1;
                    } else if (System.currentTimeMillis() - seekAppliedAt > 7000
                            && pendingSeekTarget < 0) {
                        long target = seekWatchTarget;
                        seekWatchTarget = -1;
                        seekRecoveries++;
                        if (seekRecoveries >= 2) forceSoftwareDecoder = true;
                        android.util.Log.w("BEE_SEEK", "recover target=" + target
                            + " time=" + time + " try=" + seekRecoveries
                            + " sw=" + forceSoftwareDecoder);
                        Toast.makeText(BeeVlcActivity.this,
                            "Recuperando a imagem…", Toast.LENGTH_SHORT).show();
                        playUrl(currentUrl, target);
                    }
                }
                // Vigia de travamento: tocando mas o tempo nao anda
                // por 8s = fluxo congelou; reconecta sozinho.
                if (everPlaying && mediaPlayer.isPlaying()) {
                    if (time != lastSeenTime) {
                        // tempo andando ou reiniciando = fluxo vivo
                        stallSince = 0;
                        lastSeenTime = time;
                        stallSince = 0;
                    } else {
                        if (stallSince == 0) {
                            stallSince = System.currentTimeMillis();
                        } else if (seekWatchTarget < 0 && pendingSeekTarget < 0
                                && System.currentTimeMillis() - stallSince > 5000
                                && reconnects < 12) {
                            reconnects++;
                            stallSince = 0;
                            lastSeenTime = -1;
                            Toast.makeText(BeeVlcActivity.this,
                                "Canal travou — reconectando…",
                                Toast.LENGTH_SHORT).show();
                            playUrl(currentUrl, length > 0 ? time : 0);
                        }
                    }
                }
            }
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        currentUrl = getIntent().getStringExtra("url");
        currentTitle = getIntent().getStringExtra("title");
        isLive = getIntent().getBooleanExtra("isLive", false);
        if (!isLive && channelUrls != null && currentUrl != null) {
            for (String ch : channelUrls) {
                if (currentUrl.equals(ch)) { isLive = true; break; }
            }
        }
        channelIndex = channelStartIndex;
        long startMs = getIntent().getLongExtra("startMs", 0L);
        copiesLabels = getIntent().getStringArrayExtra("copiesLabels");
        copiesUrls = getIntent().getStringArrayExtra("copiesUrls");
        channelKey = getIntent().getStringExtra("channelKey");
        queueUrls = getIntent().getStringArrayExtra("queueUrls");
        queueKeys = getIntent().getStringArrayExtra("queueKeys");
        queueTitles = getIntent().getStringArrayExtra("queueTitles");
        queueIndex = getIntent().getIntExtra("queueIndex", 0);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        surfaceView.setFocusable(false);
        surfaceView.setFocusableInTouchMode(false);
        root.addView(surfaceView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        readThemeExtras();
        ui = new BeePlayerUi(this, new BeePlayerUi.Listener() {
            @Override public void onAction(String action) { handleUiAction(action); }
            @Override public void onSeekFraction(float fraction) {
                if (mediaPlayer != null && mediaPlayer.getLength() > 0) {
                    requestSeek((long) (mediaPlayer.getLength() * fraction));
                }
            }
        }, false, queueUrls != null && queueUrls.length > 1, accent, accent2);
        ui.setLiveMode(isLive);
        ui.setTitle(currentTitle);
        ui.setPoster(getIntent().getStringExtra("poster"));
        ui.setEngine("Motor VLC");
        panels = new BeePlayerPanels(this, this, accent, accent2);
        android.content.SharedPreferences prefs =
            getSharedPreferences("bee-player", MODE_PRIVATE);
        imagePreset = prefs.getString("imagePreset", "original");
        imageValues[0] = prefs.getInt("brightness", 100);
        imageValues[1] = prefs.getInt("contrast", 100);
        imageValues[2] = prefs.getInt("saturation", 100);
        imageValues[3] = prefs.getInt("sharpness", 0);
        eqPreset = prefs.getString("eqPreset", "normal");
        ui.setBrightnessOverlay(100);
        root.addView(ui.root(), new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(root);
        hideSystemBars();

        ArrayList<String> options = new ArrayList<>();
        options.add("--http-reconnect");
        options.add("--network-caching=" + 6000);
        options.add("--live-caching=" + 6000);
        // Box fraca: quadro atrasado descarta, senao congela tentando alcancar.
        options.add("--drop-late-frames");
        options.add("--deinterlace=-1");
        // linear e mais nitido que blend (blend mistura quadros e lava).
        options.add("--deinterlace-mode=linear");
        try {
            libVLC = new LibVLC(this, options);
            mediaPlayer = new MediaPlayer(libVLC);
        } catch (Throwable t) {
            finishWithResult(false, "Motor VLC indisponivel neste aparelho.");
            return;
        }
        mediaPlayer.setEventListener(event -> {
            switch (event.type) {
                case MediaPlayer.Event.Playing:
                    everPlaying = true;
                    if (ui != null) ui.setBuffering(false);
                    handler.removeCallbacks(watchdog);
                    if (ui != null) ui.setPlaying(true);
                    break;
                case MediaPlayer.Event.Paused:
                    if (ui != null) ui.setPlaying(false);
                    break;
                case MediaPlayer.Event.EndReached:
                    if (isLive && !finished && reconnects < 12) {
                        reconnects++;
                        playUrl(currentUrl, 0);
                        break;
                    }
                    boolean autoplay = getSharedPreferences("bee-native", MODE_PRIVATE)
                        .getBoolean("autoplayNext", true);
                    if (!autoplay || !advanceQueue(1)) finishWithResult(true, null);
                    break;
                case MediaPlayer.Event.Buffering:
                    android.util.Log.i("BEE_SEEK", "buffering "
                        + event.getBuffering() + "%");
                    if (ui != null) ui.setBuffering(event.getBuffering() < 100);
                    break;
                case MediaPlayer.Event.EncounteredError:
                    finishWithResult(false, "O motor VLC nao conseguiu reproduzir este video.");
                    break;
                default:
                    break;
            }
        });

        if (currentUrl == null || currentUrl.isEmpty()) {
            finishWithResult(false, "Endereco do video vazio.");
            return;
        }
        playUrl(currentUrl, startMs);
        handler.post(progressTick);
        ui.show();
        ui.focusFirst();
    }

    private void playUrl(String url, long startMs) {
        currentUrl = url;
        pendingSeekTarget = -1;
        handler.removeCallbacks(applyPendingSeek);
        everPlaying = false;
        lastSeenTime = -1;
        stallSince = 0;
        handler.removeCallbacks(watchdog);
        handler.postDelayed(watchdog, 25000);
        IVLCVout vout = mediaPlayer.getVLCVout();
        if (!vout.areViewsAttached()) {
            vout.setVideoView(surfaceView);
            vout.attachViews();
        }
        vout.setWindowSize(getResources().getDisplayMetrics().widthPixels,
            getResources().getDisplayMetrics().heightPixels);
        Media media = new Media(libVLC, Uri.parse(url));
        media.setHWDecoderEnabled(!forceSoftwareDecoder, isLive && !forceSoftwareDecoder);
        media.addOption(":network-caching=" + 6000);
        media.addOption(":live-caching=" + 6000);
        media.addOption(":http-reconnect");
        // Imagem de verdade no VLC: contraste/cor/nitidez no video,
        // igual o ajuste que o player nativo faz. Sem veu branco.
        String filters = "adjust";
        if (imageValues[3] > 0) filters += ":sharpen";
        media.addOption(":video-filter=" + filters);
        media.addOption(":brightness=" + (imageValues[0] / 100f));
        media.addOption(":contrast=" + (imageValues[1] / 100f));
        media.addOption(":saturation=" + (imageValues[2] / 100f));
        media.addOption(":gamma=1.0");
        if (imageValues[3] > 0) {
            media.addOption(":sharpen-sigma="
                + String.format(java.util.Locale.ROOT, "%.3f",
                    0.02f + imageValues[3] / 100f * 0.10f));
        }
        if (startMs > 0 && !isLive) {
            // Comeca ja no ponto, sem seek depois de abrir: seek em
            // fluxo recem-aberto era outro caminho pra tela preta.
            media.addOption(":start-time=" + (startMs / 1000));
        }
        mediaPlayer.setMedia(media);
        media.release();
        mediaPlayer.play();
        if (ui != null) ui.setTitle(currentTitle);
    }

    private void reportEpisode(boolean ended) {
        if (queueKeys == null || queueIndex < 0 || queueIndex >= queueKeys.length
                || queueKeys[queueIndex] == null || mediaPlayer == null) return;
        long pos = Math.max(0, mediaPlayer.getTime());
        long dur = Math.max(0, mediaPlayer.getLength());
        if (pos > 5000 || ended) {
            BeeNativeStore.markEpisode(this, queueKeys[queueIndex],
                ended && dur > 0 ? dur / 1000.0 : pos / 1000.0, dur / 1000.0);
        }
    }

    private boolean advanceQueue(int delta) {
        if (queueUrls == null || queueUrls.length < 2) return false;
        int next = queueIndex + delta;
        if (next < 0 || next >= queueUrls.length) return false;
        reportEpisode(false);
        queueIndex = next;
        currentTitle = queueTitles != null && next < queueTitles.length
            ? queueTitles[next] : currentTitle;
        playUrl(queueUrls[next], 0);
        Toast.makeText(this, currentTitle, Toast.LENGTH_SHORT).show();
        return true;
    }

    /** Troca de canal em tela cheia, com volta circular na lista. */
    private boolean zap(int delta) {
        if (!isLive || channelUrls == null || channelUrls.length < 2) return false;
        int next = (channelIndex + delta) % channelUrls.length;
        if (next < 0) next += channelUrls.length;
        channelIndex = next;
        copiesLabels = null; // copias eram do canal anterior
        copiesUrls = null;
        channelKey = null;
        currentTitle = channelTitles != null && next < channelTitles.length
            ? channelTitles[next] : currentTitle;
        reconnects = 0;
        if (ui != null) {
            ui.setTitle(currentTitle);
            if (channelLogos != null && next < channelLogos.length) {
                ui.setPoster(channelLogos[next]);
            }
            ui.show();
        }
        playUrl(channelUrls[next], 0);
        return true;
    }

    private void handleUiAction(String action) {
        switch (action) {
            case "back": finishWithResult(false, null); break;
            case "playpause":
                if (mediaPlayer != null) {
                    if (mediaPlayer.isPlaying()) mediaPlayer.pause();
                    else mediaPlayer.play();
                }
                break;
            case "back10": seekBy(-10000); break;
            case "fwd10": seekBy(10000); break;
            case "prev": advanceQueue(-1); break;
            case "next": advanceQueue(1); break;
            case "audio": pickAudioTrackDialog(); break;
            case "subtitle": ui.showPanel("Legendas", panels.buildSubtitles()); break;
            case "quality": ui.showPanel(qualityTitle(), panels.buildQuality()); break;
            case "image": ui.showPanel("Melhorar imagem", panels.buildImage()); break;
            case "sound": ui.showPanel("Som do aparelho", panels.buildSound()); break;
            case "cast": ui.showPanel("Transmitir pra TV", panels.buildCast()); break;
            case "speed":
                speedIndex = (speedIndex + 1) % speeds.length;
                if (mediaPlayer != null) mediaPlayer.setRate(speeds[speedIndex]);
                Toast.makeText(this, "Velocidade: " + speeds[speedIndex] + "x",
                    Toast.LENGTH_SHORT).show();
                break;
            case "aspect":
                ui.showPanel("Formato do vídeo", panels.buildAspect());
                break;
            case "sleep": cycleSleep(); break;
            default: break;
        }
    }

    private void seekBy(long deltaMs) {
        if (mediaPlayer == null || isLive) return;
        // Acumula a partir do alvo pendente, nao do tempo atual
        // (que fica velho enquanto o seek anterior nao aplica).
        long base = pendingSeekTarget >= 0
            ? pendingSeekTarget : mediaPlayer.getTime();
        requestSeek(base + deltaMs);
    }

    private void pickAudioTrackDialog() {
        if (mediaPlayer == null) return;
        MediaPlayer.TrackDescription[] tracks = mediaPlayer.getAudioTracks();
        if (tracks == null || tracks.length == 0) {
            Toast.makeText(this, "Nenhuma faixa de audio encontrada.",
                Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[tracks.length];
        int current = mediaPlayer.getAudioTrack();
        int checked = -1;
        for (int i = 0; i < tracks.length; i++) {
            labels[i] = tracks[i].name != null ? tracks[i].name : "Audio " + (i + 1);
            if (tracks[i].id == current) checked = i;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Faixa de audio")
            .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                mediaPlayer.setAudioTrack(tracks[which].id);
                dialog.dismiss();
                if (ui != null) ui.poke();
            })
            .setNegativeButton("Fechar", null)
            .show();
    }

    private void pickSubtitleTrack() {
        if (mediaPlayer == null) return;
        MediaPlayer.TrackDescription[] tracks = mediaPlayer.getSpuTracks();
        if (tracks == null || tracks.length == 0) {
            Toast.makeText(this, "Nenhuma legenda embutida neste video.",
                Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[tracks.length + 1];
        labels[0] = "Desligar legenda";
        int current = mediaPlayer.getSpuTrack();
        int checked = current < 0 ? 0 : -1;
        for (int i = 0; i < tracks.length; i++) {
            labels[i + 1] = tracks[i].name != null ? tracks[i].name : "Legenda " + (i + 1);
            if (tracks[i].id == current) checked = i + 1;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Legenda")
            .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                mediaPlayer.setSpuTrack(which == 0 ? -1 : tracks[which - 1].id);
                dialog.dismiss();
                if (ui != null) ui.poke();
            })
            .setNegativeButton("Fechar", null)
            .show();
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

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || keyCode == KeyEvent.KEYCODE_SPACE) {
            if (mediaPlayer != null) {
                if (mediaPlayer.isPlaying()) mediaPlayer.pause();
                else mediaPlayer.play();
            }
            if (ui != null) ui.poke();
            return true;
        }
        if (ui != null && !ui.isVisible()) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { seekBy(-10000); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { seekBy(10000); return true; }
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
                if (mediaPlayer != null) {
                    if (mediaPlayer.isPlaying()) mediaPlayer.pause();
                    else mediaPlayer.play();
                }
                if (ui != null) ui.poke();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_CHANNEL_UP
                    || keyCode == KeyEvent.KEYCODE_PAGE_DOWN
                    || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
                if (zap(1)) return true;
            }
            if (keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN
                    || keyCode == KeyEvent.KEYCODE_PAGE_UP
                    || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                if (zap(-1)) return true;
            }
            if (ui != null && !ui.isVisible()) {
                if (isLive && keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    if (zap(-1)) return true;
                }
                if (isLive && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (zap(1)) return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { seekBy(-10000); ui.show(); return true; }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { seekBy(10000); ui.show(); return true; }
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

    private void finishWithResult(boolean ended, String error) {
        if (finished) return;
        finished = true;
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(progressTick);
        handler.removeCallbacks(applyPendingSeek);
        if (sleepRunnable != null) handler.removeCallbacks(sleepRunnable);
        reportEpisode(ended);
        long positionMs = mediaPlayer != null ? Math.max(0, mediaPlayer.getTime()) : 0;
        long durationMs = mediaPlayer != null ? Math.max(0, mediaPlayer.getLength()) : 0;
        BeePlayerActivity.ResultCallback cb = callback;
        callback = null;
        if (cb != null) cb.onResult(positionMs, durationMs, ended, error);
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (mediaPlayer != null && mediaPlayer.isPlaying()) mediaPlayer.pause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(watchdog);
        if (mediaPlayer != null) {
            try {
                IVLCVout vout = mediaPlayer.getVLCVout();
                if (vout.areViewsAttached()) vout.detachViews();
            } catch (Throwable ignored) {}
            mediaPlayer.release();
            mediaPlayer = null;
        }
        if (libVLC != null) {
            libVLC.release();
            libVLC = null;
        }
        if (!finished && callback != null) {
            BeePlayerActivity.ResultCallback cb = callback;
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
                controller.hide(WindowInsets.Type.statusBars()
                    | WindowInsets.Type.navigationBars());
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

    // ---------- Paineis no motor VLC ----------
    @Override public String qualityTitle() {
        try {
            org.videolan.libvlc.interfaces.IMedia.VideoTrack track =
                mediaPlayer != null ? mediaPlayer.getCurrentVideoTrack() : null;
            if (track != null && track.width > 0) {
                return "Qualidade · agora " + track.width + "×" + track.height;
            }
        } catch (Throwable ignored) {}
        return "Qualidade";
    }

    @Override public String qualityBody() {
        if (copiesLabels != null && copiesLabels.length > 1) {
            return "Este canal tem " + copiesLabels.length + " cópias no teu "
                + "painel. Escolhe a cópia aqui embaixo — HD costuma ser mais "
                + "nítido que FHD em box 720p, SD aguenta internet fraca.";
        }
        return "Teu painel só mandou uma cópia deste título, então não tem outra "
            + "resolução pra trocar — nenhum app consegue inventar pixel que o "
            + "servidor não enviou. O ajuste de imagem (brilho, contraste, "
            + "cor e nitidez) vale nos dois motores, no painel Imagem.";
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
        playUrl(copiesUrls[index], isLive || mediaPlayer == null ? 0 : Math.max(0, mediaPlayer.getTime()));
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
        getSharedPreferences("bee-player", MODE_PRIVATE).edit()
            .putString("imagePreset", preset)
            .putInt("brightness", brightness)
            .putInt("contrast", contrast)
            .putInt("saturation", saturation)
            .putInt("sharpness", sharpness)
            .apply();
        if (ui != null) ui.setBrightnessOverlay(100);
        // Filtro novo so entra reiniciando o fluxo: espera parar de mexer
        // (800ms) pra nao travar a cada clique/slider.
        if (imageRestart != null) handler.removeCallbacks(imageRestart);
        imageRestart = () -> {
            if (mediaPlayer != null && currentUrl != null && !finished) {
                long pos = isLive ? 0 : Math.max(0, mediaPlayer.getTime());
                playUrl(currentUrl, pos);
            }
        };
        handler.postDelayed(imageRestart, 800);
    }

    @Override public String[] aspectOptions() {
        return new String[]{"Original", "Preencher tela", "Esticar",
            "16:9", "4:3", "21:9 Cinema"};
    }

    @Override public int aspectIndex() { return aspectIndex; }

    @Override public void setAspectIndex(int index) {
        aspectIndex = index;
        float videoAspect = 0f;
        try {
            if (mediaPlayer != null && mediaPlayer.getCurrentVideoTrack() != null
                    && mediaPlayer.getCurrentVideoTrack().width > 0
                    && mediaPlayer.getCurrentVideoTrack().height > 0) {
                videoAspect = (float) mediaPlayer.getCurrentVideoTrack().width
                    / mediaPlayer.getCurrentVideoTrack().height;
            }
        } catch (Throwable ignored) {}
        float screenAspect = (float) getResources().getDisplayMetrics().widthPixels
            / getResources().getDisplayMetrics().heightPixels;
        final float va = videoAspect;
        if (surfaceView != null) {
            surfaceView.post(() -> BeeAspect.apply(surfaceView, index,
                va, screenAspect));
        }
        Toast.makeText(this, "Formato: " + aspectOptions()[index],
            Toast.LENGTH_SHORT).show();
    }

    @Override public void pickAudioTrack() { pickAudioTrackDialog(); }
    @Override public String eqPreset() { return eqPreset; }
    @Override public double[] eqBands() { return BeeAudioPlugin.currentBands(); }
    @Override public int[] eqExtras() { return BeeAudioPlugin.currentExtras(); }

    @Override
    public void applyEq(String preset, double[] bands, int bass, int surround, int loudness) {
        eqPreset = preset;
        getSharedPreferences("bee-player", MODE_PRIVATE).edit()
            .putString("eqPreset", preset).apply();
        BeeAudioPlugin.applyEqNative(bands, bass, surround, loudness);
        applyVlcEq(bands, bass, loudness);
    }

    /** Equalizador de verdade dentro do VLC (sessao do Android nao pega nele). */
    private void applyVlcEq(double[] bands, int bass, int loudness) {
        if (mediaPlayer == null || bands == null) return;
        try {
            MediaPlayer.Equalizer eq = MediaPlayer.Equalizer.create();
            int count = MediaPlayer.Equalizer.getBandCount();
            for (int i = 0; i < count; i++) {
                double pos = count <= 1 ? 0
                    : i * (bands.length - 1) / (double) (count - 1);
                int lo = (int) Math.floor(pos);
                int hi = Math.min(bands.length - 1, lo + 1);
                double amp = bands[lo] + (bands[hi] - bands[lo]) * (pos - lo);
                if (i < 2) amp += bass / 12.0;
                eq.setAmp(i, (float) Math.max(-20, Math.min(20, amp)));
            }
            eq.setPreAmp((float) Math.max(-12, Math.min(12, loudness / 8.0)));
            mediaPlayer.setEqualizer(eq);
        } catch (Throwable ignored) {}
    }

    @Override public java.util.List<String> subtitleOptions() {
        java.util.List<String> options = new java.util.ArrayList<>();
        options.add("Desligar legenda");
        spuIds.clear();
        spuIds.add(-1);
        if (mediaPlayer != null) {
            MediaPlayer.TrackDescription[] tracks = mediaPlayer.getSpuTracks();
            if (tracks != null) {
                for (MediaPlayer.TrackDescription track : tracks) {
                    if (track.id < 0) continue;
                    options.add(track.name != null ? track.name : "Legenda");
                    spuIds.add(track.id);
                }
            }
        }
        return options;
    }

    @Override public int subtitleSelected() {
        if (mediaPlayer == null) return 0;
        int current = mediaPlayer.getSpuTrack();
        int index = spuIds.indexOf(current);
        return index >= 0 ? index : 0;
    }

    @Override public void selectSubtitle(int index) {
        if (mediaPlayer == null || index < 0 || index >= spuIds.size()) return;
        mediaPlayer.setSpuTrack(spuIds.get(index));
        Toast.makeText(this, index == 0 ? "Legenda desligada." : "Legenda ligada.",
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
        if (mediaPlayer == null) return;
        boolean ok = mediaPlayer.addSlave(
            org.videolan.libvlc.interfaces.IMedia.Slave.Type.Subtitle, uri, true);
        Toast.makeText(this, ok ? successMessage
            : "O motor VLC não aceitou essa legenda. Tenta no player principal.",
            Toast.LENGTH_LONG).show();
        if (ok && ui != null) ui.hidePanel();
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
            Toast.makeText(this,
                "Abre o Smart View / Transmitir nas configurações do aparelho.",
                Toast.LENGTH_LONG).show();
        }
    }

    @Override public void copyStreamLink() {
        android.content.ClipboardManager clipboard =
            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null && currentUrl != null) {
            clipboard.setPrimaryClip(
                android.content.ClipData.newPlainText("stream", currentUrl));
            Toast.makeText(this,
                "Link copiado. Ele leva tua conta junto — não compartilha.",
                Toast.LENGTH_LONG).show();
        }
    }


}
