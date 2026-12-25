package br.com.nexustv.app;

import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import androidx.mediarouter.app.MediaRouteChooserDialog;
import androidx.mediarouter.media.MediaRouteSelector;
import com.google.android.gms.cast.CastMediaControlIntent;
import com.google.android.gms.cast.MediaInfo;
import com.google.android.gms.cast.MediaLoadRequestData;
import com.google.android.gms.cast.MediaMetadata;
import com.google.android.gms.cast.framework.CastContext;
import com.google.android.gms.cast.framework.CastSession;
import com.google.android.gms.cast.framework.SessionManager;
import com.google.android.gms.cast.framework.SessionManagerListener;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;
import com.google.android.gms.common.images.WebImage;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Transmitir pra TV: abre o stream num player externo (VLC/MX Player),
 * de onde dá pra mandar pra Chromecast/DLNA, ou abre os ajustes de
 * transmissão de tela do Android (Smart View / Transmitir).
 */
@CapacitorPlugin(name = "BeeCast")
public class BeeCastPlugin extends Plugin {

    @PluginMethod
    public void openExternal(PluginCall call) {
        String url = call.getString("url", "");
        String title = call.getString("title", "BUMBLEE BEE TV");
        JSObject ret = new JSObject();
        if (url == null || url.isEmpty()) {
            ret.put("ok", false);
            ret.put("error", "sem URL");
            call.resolve(ret);
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            String lower = url.toLowerCase();
            String type = lower.contains(".m3u8") ? "application/x-mpegURL" : "video/*";
            intent.setDataAndType(Uri.parse(url), type);
            intent.putExtra("title", title);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(intent, "Abrir em qual player?");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(chooser);
            ret.put("ok", true);
        } catch (Throwable e) {
            ret.put("ok", false);
            ret.put("error", e.getMessage());
        }
        call.resolve(ret);
    }

    @PluginMethod
    public void castSettings(PluginCall call) {
        JSObject ret = new JSObject();
        try {
            Intent intent = new Intent(Settings.ACTION_CAST_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            ret.put("ok", true);
        } catch (Throwable e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_WIRELESS_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(fallback);
                ret.put("ok", true);
            } catch (Throwable e2) {
                ret.put("ok", false);
                ret.put("error", e2.getMessage());
            }
        }
        call.resolve(ret);
    }

    // ---- Chromecast direto (receptor padrao do Google) ----
    private CastContext castContext;
    private String pendingUrl = "";
    private String pendingTitle = "";
    private String pendingPoster = "";
    private boolean pendingLive = false;
    private boolean listenerOn = false;

    private final SessionManagerListener<CastSession> sessionListener =
        new SessionManagerListener<CastSession>() {
            @Override public void onSessionStarted(CastSession session, String id) {
                loadOnCast(session);
                sendCastState(session);
            }
            @Override public void onSessionResumed(CastSession session, boolean wasSuspended) {
                loadOnCast(session);
                sendCastState(session);
            }
            @Override public void onSessionEnded(CastSession session, int error) {
                JSObject ev = new JSObject();
                ev.put("type", "state"); ev.put("connected", false); ev.put("playing", false);
                notifyListeners("cast", ev);
            }
            @Override public void onSessionStarting(CastSession s) {}
            @Override public void onSessionStartFailed(CastSession s, int e) {
                JSObject ev = new JSObject();
                ev.put("type", "error");
                ev.put("message", "Nao consegui conectar no Chromecast (erro " + e + ").");
                notifyListeners("cast", ev);
            }
            @Override public void onSessionEnding(CastSession s) {}
            @Override public void onSessionResuming(CastSession s, String id) {}
            @Override public void onSessionResumeFailed(CastSession s, int e) {}
            @Override public void onSessionSuspended(CastSession s, int reason) {}
        };

    private CastSession currentSession() {
        if (castContext == null) return null;
        return castContext.getSessionManager().getCurrentCastSession();
    }

    private void sendCastState(CastSession session) {
        JSObject ev = new JSObject();
        ev.put("type", "state");
        ev.put("connected", session != null && session.isConnected());
        RemoteMediaClient client = session != null ? session.getRemoteMediaClient() : null;
        ev.put("playing", client != null && client.isPlaying());
        ev.put("device", session != null && session.getCastDevice() != null
            ? session.getCastDevice().getFriendlyName() : "");
        notifyListeners("cast", ev);
    }

    private void loadOnCast(CastSession session) {
        if (session == null || pendingUrl.isEmpty()) return;
        RemoteMediaClient client = session.getRemoteMediaClient();
        if (client == null) return;
        String lower = pendingUrl.toLowerCase();
        String type = lower.contains(".m3u8") ? "application/x-mpegURL"
            : lower.contains(".mpd") ? "application/dash+xml"
            : lower.contains(".mkv") ? "video/x-matroska"
            : lower.contains(".webm") ? "video/webm"
            : "video/mp4";
        MediaMetadata metadata = new MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE);
        metadata.putString(MediaMetadata.KEY_TITLE, pendingTitle);
        if (!pendingPoster.isEmpty()) {
            try { metadata.addImage(new WebImage(Uri.parse(pendingPoster))); }
            catch (Throwable ignored) {}
        }
        MediaInfo info = new MediaInfo.Builder(pendingUrl)
            .setStreamType(pendingLive ? MediaInfo.STREAM_TYPE_LIVE : MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(type)
            .setMetadata(metadata)
            .build();
        client.load(new MediaLoadRequestData.Builder()
            .setMediaInfo(info)
            .setAutoplay(true)
            .build());
        client.registerCallback(new RemoteMediaClient.Callback() {
            @Override public void onStatusUpdated() { sendCastState(currentSession()); }
        });
    }

    @PluginMethod
    public void castStart(PluginCall call) {
        pendingUrl = call.getString("url", "");
        pendingTitle = call.getString("title", "BUMBLEE BEE TV");
        pendingPoster = call.getString("poster", "");
        pendingLive = Boolean.TRUE.equals(call.getBoolean("live", false));
        if (getActivity() == null) { call.reject("sem tela"); return; }
        getActivity().runOnUiThread(() -> {
            try {
                if (castContext == null) {
                    castContext = CastContext.getSharedInstance(getContext());
                }
                SessionManager sm = castContext.getSessionManager();
                if (!listenerOn) {
                    sm.addSessionManagerListener(sessionListener, CastSession.class);
                    listenerOn = true;
                }
                CastSession session = sm.getCurrentCastSession();
                if (session != null && session.isConnected()) {
                    loadOnCast(session);
                    sendCastState(session);
                } else {
                    MediaRouteSelector selector = new MediaRouteSelector.Builder()
                        .addControlCategory(CastMediaControlIntent.categoryForCast(
                            CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
                        .build();
                    MediaRouteChooserDialog dialog = new MediaRouteChooserDialog(getActivity());
                    dialog.setRouteSelector(selector);
                    dialog.show();
                }
                call.resolve(new JSObject().put("ok", true));
            } catch (Throwable e) {
                call.reject(e.getMessage() != null ? e.getMessage() : "Chromecast indisponivel");
            }
        });
    }

    @PluginMethod
    public void castToggle(PluginCall call) {
        if (getActivity() != null) getActivity().runOnUiThread(() -> {
            CastSession session = currentSession();
            RemoteMediaClient client = session != null ? session.getRemoteMediaClient() : null;
            if (client == null) return;
            if (client.isPlaying()) client.pause(); else client.play();
            sendCastState(session);
        });
        call.resolve();
    }

    @PluginMethod
    public void castStop(PluginCall call) {
        if (getActivity() != null) getActivity().runOnUiThread(() -> {
            if (castContext != null) {
                castContext.getSessionManager().endCurrentSession(true);
            }
        });
        call.resolve();
    }
}
