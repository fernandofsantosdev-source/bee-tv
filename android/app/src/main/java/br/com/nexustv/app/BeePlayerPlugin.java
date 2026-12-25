package br.com.nexustv.app;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Player nativo (Media3/ExoPlayer) atras da WebView transparente:
 * a interface continua sendo a do app (paineis, controles), mas quem
 * decodifica o video e o Android - 4K/HEVC, MKV, TS bruto, AC3 etc.
 */
@OptIn(markerClass = UnstableApi.class)
@CapacitorPlugin(name = "BeePlayer")
public class BeePlayerPlugin extends Plugin {
    private ExoPlayer player;
    private PlayerView playerView;
    private DefaultTrackSelector trackSelector;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String aspectMode = "original";
    private boolean tickerOn = false;

    // Listas achatadas das faixas atuais, na mesma ordem enviada pro JS.
    private final List<TrackGroup> audioGroups = new ArrayList<>();
    private final List<Integer> audioIndexes = new ArrayList<>();
    private final List<TrackGroup> textGroups = new ArrayList<>();
    private final List<Integer> textIndexes = new ArrayList<>();
    private final List<TrackGroup> videoGroups = new ArrayList<>();
    private final List<Integer> videoIndexes = new ArrayList<>();

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            sendState(null);
            if (tickerOn) handler.postDelayed(this, 500);
        }
    };

    private void ui(Runnable r) {
        if (getActivity() != null) getActivity().runOnUiThread(r);
    }

    /** Abre o player nativo em tela propria e resolve quando ele fecha. */
    @PluginMethod
    public void playNative(PluginCall call) {
        String url = call.getString("url", "");
        String title = call.getString("title", "");
        long startMs = call.getLong("startMs", 0L);
        String buffer = call.getString("buffer", "normal");
        String poster = call.getString("poster", "");
        ui(() -> {
            BeePlayerActivity.callback = (positionMs, durationMs, ended, error) -> {
                JSObject ret = new JSObject();
                ret.put("position", positionMs / 1000.0);
                ret.put("duration", durationMs / 1000.0);
                ret.put("ended", ended);
                if (error != null) ret.put("error", error);
                call.resolve(ret);
            };
            Intent intent = new Intent(getContext(), BeePlayerActivity.class);
            intent.putExtra("url", url);
            intent.putExtra("title", title);
            intent.putExtra("startMs", startMs);
            intent.putExtra("buffer", buffer);
            intent.putExtra("poster", poster);
            intent.putExtra("accent", call.getString("accent", "#FFC400"));
            intent.putExtra("accent2", call.getString("accent2", "#FFD23F"));
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            getActivity().startActivity(intent);
            getActivity().overridePendingTransition(0, 0);
        });
    }

    @PluginMethod
    public void load(PluginCall call) {
        String url = call.getString("url", "");
        long startMs = call.getLong("startMs", 0L);
        String buffer = call.getString("buffer", "normal");
        ui(() -> {
            ensurePlayer(buffer);
            attachView();
            MediaItem item = MediaItem.fromUri(Uri.parse(url));
            player.setMediaItem(item, startMs > 0 ? startMs : 0);
            player.prepare();
            player.setPlayWhenReady(true);
            BeeAudioPlugin.attachSession(player.getAudioSessionId());
            applyAspect();
            startTicker();
            sendState(null);
        });
        call.resolve(new JSObject().put("ok", true));
    }

    private void ensurePlayer(String buffer) {
        if (player != null) return;
        trackSelector = new DefaultTrackSelector(getContext());
        trackSelector.setParameters(trackSelector.buildUponParameters()
            .setPreferredAudioLanguage("pt")
            .setPreferredTextLanguage("pt")
            .build());
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
            .setUserAgent("BUMBLEE BEE TV (Android; Media3)")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000);
        int maxBuffer = "low".equals(buffer) ? 30000 : "high".equals(buffer) ? 120000 : 60000;
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
            .setBufferDurationsMs(15000, maxBuffer, 2500, 5000)
            .build();
        player = new ExoPlayer.Builder(getContext())
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(new DefaultMediaSourceFactory(http))
            .setLoadControl(loadControl)
            .build();
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) { sendState(null); }
            @Override public void onIsPlayingChanged(boolean isPlaying) { sendState(null); }
            @Override public void onTracksChanged(Tracks tracks) { sendTracks(tracks); }
            @Override public void onVideoSizeChanged(VideoSize size) { sendState(null); }
            @Override public void onPlayerError(PlaybackException error) {
                JSObject ev = new JSObject();
                ev.put("type", "error");
                ev.put("code", error.errorCode);
                ev.put("message", error.getMessage() != null ? error.getMessage() : "erro de reproducao");
                notifyListeners("state", ev);
            }
        });
        playerView = new PlayerView(getContext());
        playerView.setUseController(false);
        playerView.setKeepScreenOn(true);
        playerView.setPlayer(player);
        if (playerView.getSubtitleView() != null) {
            playerView.getSubtitleView().setApplyEmbeddedStyles(true);
        }
    }

    private void attachView() {
        WebView webView = getBridge().getWebView();
        ViewGroup parent = (ViewGroup) webView.getParent();
        if (parent == null || playerView == null) return;
        if (playerView.getParent() == null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            parent.addView(playerView, 0, lp);
        }
        playerView.setVisibility(android.view.View.VISIBLE);
        webView.setBackgroundColor(Color.TRANSPARENT);
    }

    private void detachView() {
        WebView webView = getBridge().getWebView();
        if (playerView != null && playerView.getParent() instanceof ViewGroup) {
            ((ViewGroup) playerView.getParent()).removeView(playerView);
        }
        webView.setBackgroundColor(Color.parseColor("#050505"));
    }

    private void startTicker() {
        if (tickerOn) return;
        tickerOn = true;
        handler.post(ticker);
    }

    private void sendState(String ignored) {
        if (player == null) return;
        JSObject ev = new JSObject();
        ev.put("type", "state");
        ev.put("playing", player.isPlaying());
        ev.put("waiting", player.getPlaybackState() == Player.STATE_BUFFERING);
        ev.put("ended", player.getPlaybackState() == Player.STATE_ENDED);
        ev.put("position", Math.max(0, player.getCurrentPosition()) / 1000.0);
        long dur = player.getDuration();
        ev.put("duration", dur == C.TIME_UNSET ? 0 : dur / 1000.0);
        VideoSize vs = player.getVideoSize();
        ev.put("width", vs.width);
        ev.put("height", vs.height);
        notifyListeners("state", ev);
    }

    private void sendTracks(Tracks tracks) {
        audioGroups.clear(); audioIndexes.clear();
        textGroups.clear(); textIndexes.clear();
        videoGroups.clear(); videoIndexes.clear();
        JSArray audio = new JSArray();
        JSArray subs = new JSArray();
        JSArray video = new JSArray();
        for (Tracks.Group group : tracks.getGroups()) {
            int type = group.getType();
            for (int i = 0; i < group.length; i++) {
                Format f = group.getTrackFormat(i);
                boolean selected = group.isTrackSelected(i);
                if (type == C.TRACK_TYPE_AUDIO) {
                    audioGroups.add(group.getMediaTrackGroup()); audioIndexes.add(i);
                    JSObject o = new JSObject();
                    o.put("label", f.label != null ? f.label : (f.language != null ? f.language : "Audio " + audio.length()));
                    o.put("lang", f.language != null ? f.language : "");
                    o.put("selected", selected);
                    audio.put(o);
                } else if (type == C.TRACK_TYPE_TEXT) {
                    textGroups.add(group.getMediaTrackGroup()); textIndexes.add(i);
                    JSObject o = new JSObject();
                    o.put("label", f.label != null ? f.label : (f.language != null ? f.language : "Legenda " + subs.length()));
                    o.put("lang", f.language != null ? f.language : "");
                    o.put("selected", selected);
                    subs.put(o);
                } else if (type == C.TRACK_TYPE_VIDEO) {
                    videoGroups.add(group.getMediaTrackGroup()); videoIndexes.add(i);
                    JSObject o = new JSObject();
                    o.put("width", f.width);
                    o.put("height", f.height);
                    o.put("bitrate", f.bitrate);
                    o.put("selected", selected);
                    video.put(o);
                }
            }
        }
        JSObject ev = new JSObject();
        ev.put("type", "tracks");
        ev.put("audio", audio);
        ev.put("subs", subs);
        ev.put("video", video);
        notifyListeners("state", ev);
    }

    @PluginMethod
    public void play(PluginCall call) {
        ui(() -> { if (player != null) player.setPlayWhenReady(true); });
        call.resolve();
    }

    @PluginMethod
    public void pause(PluginCall call) {
        ui(() -> { if (player != null) player.setPlayWhenReady(false); });
        call.resolve();
    }

    @PluginMethod
    public void seekTo(PluginCall call) {
        long ms = Math.round(call.getDouble("seconds", 0.0) * 1000);
        ui(() -> { if (player != null) player.seekTo(Math.max(0, ms)); });
        call.resolve();
    }

    @PluginMethod
    public void setVolume(PluginCall call) {
        float v = call.getFloat("volume", 1f);
        ui(() -> { if (player != null) player.setVolume(Math.max(0f, Math.min(1f, v))); });
        call.resolve();
    }

    @PluginMethod
    public void selectTrack(PluginCall call) {
        String kind = call.getString("kind", "text");
        int index = call.getInt("index", -1);
        ui(() -> {
            if (trackSelector == null) return;
            int type = "audio".equals(kind) ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_TEXT;
            List<TrackGroup> groups = "audio".equals(kind) ? audioGroups : textGroups;
            List<Integer> indexes = "audio".equals(kind) ? audioIndexes : textIndexes;
            DefaultTrackSelector.Parameters.Builder b = trackSelector.buildUponParameters();
            if (index < 0 || index >= groups.size()) {
                b.setTrackTypeDisabled(type, true);
            } else {
                b.setTrackTypeDisabled(type, false);
                b.setOverrideForType(new TrackSelectionOverride(
                    groups.get(index), Collections.singletonList(indexes.get(index))));
            }
            trackSelector.setParameters(b.build());
        });
        call.resolve();
    }

    @PluginMethod
    public void cycleAudio(PluginCall call) {
        ui(() -> {
            if (player == null || audioGroups.size() < 2) return;
            int current = -1;
            Tracks tracks = player.getCurrentTracks();
            int flat = 0;
            for (Tracks.Group group : tracks.getGroups()) {
                if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
                for (int i = 0; i < group.length; i++, flat++) {
                    if (group.isTrackSelected(i)) current = flat;
                }
            }
            int next = (current + 1) % audioGroups.size();
            DefaultTrackSelector.Parameters.Builder b = trackSelector.buildUponParameters();
            b.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false);
            b.setOverrideForType(new TrackSelectionOverride(
                audioGroups.get(next), Collections.singletonList(audioIndexes.get(next))));
            trackSelector.setParameters(b.build());
        });
        call.resolve();
    }

    @PluginMethod
    public void selectQuality(PluginCall call) {
        int index = call.getInt("index", -1);
        ui(() -> {
            if (trackSelector == null) return;
            DefaultTrackSelector.Parameters.Builder b = trackSelector.buildUponParameters();
            if (index < 0 || index >= videoGroups.size()) {
                b.clearOverridesOfType(C.TRACK_TYPE_VIDEO);
            } else {
                b.setOverrideForType(new TrackSelectionOverride(
                    videoGroups.get(index), Collections.singletonList(videoIndexes.get(index))));
            }
            trackSelector.setParameters(b.build());
        });
        call.resolve();
    }

    @PluginMethod
    public void setAspect(PluginCall call) {
        aspectMode = call.getString("mode", "original");
        ui(this::applyAspect);
        call.resolve();
    }

    private void applyAspect() {
        if (playerView == null) return;
        ViewGroup parent = (ViewGroup) playerView.getParent();
        int pw = parent != null ? parent.getWidth() : 0;
        int ph = parent != null ? parent.getHeight() : 0;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        switch (aspectMode) {
            case "preencher":
                playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
                break;
            case "esticar":
                playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL);
                break;
            case "16:9": case "4:3": case "21:9": {
                playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL);
                double ratio = "16:9".equals(aspectMode) ? 16.0 / 9
                    : "4:3".equals(aspectMode) ? 4.0 / 3 : 21.0 / 9;
                if (pw > 0 && ph > 0) {
                    int w = (int) Math.min(pw, ph * ratio);
                    int h = (int) Math.min(ph, pw / ratio);
                    lp = new FrameLayout.LayoutParams(w, h);
                    lp.gravity = Gravity.CENTER;
                }
                break;
            }
            default:
                playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        }
        playerView.setLayoutParams(lp);
    }

    @PluginMethod
    public void stop(PluginCall call) {
        ui(this::releasePlayer);
        call.resolve();
    }

    private void releasePlayer() {
        tickerOn = false;
        handler.removeCallbacks(ticker);
        if (player != null) {
            player.stop();
            player.release();
            player = null;
        }
        if (playerView != null) playerView.setPlayer(null);
        detachView();
    }

    @Override
    protected void handleOnPause() {
        ui(() -> { if (player != null && player.isPlaying()) player.setPlayWhenReady(false); });
    }

    @Override
    protected void handleOnDestroy() {
        ui(this::releasePlayer);
    }

    /** Confirmacao de saida da home: fecha o app de verdade. */
    @PluginMethod
    public void exitApp(PluginCall call) {
        call.resolve();
        if (getActivity() != null) getActivity().finishAffinity();
    }
}
