package br.com.nexustv.app;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import androidx.core.content.FileProvider;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Atualizacao do proprio app (pensado pra TV): baixa o APK novo e abre
 * o instalador do Android por cima, mantendo conta e ajustes.
 * O JS confere um version.json publico e so chama aqui se houver versao nova.
 */
@CapacitorPlugin(name = "BeeUpdate")
public class BeeUpdatePlugin extends Plugin {

    @PluginMethod
    public void getVersion(PluginCall call) {
        JSObject ret = new JSObject();
        try {
            PackageInfo info = getContext().getPackageManager()
                .getPackageInfo(getContext().getPackageName(), 0);
            ret.put("versionCode", info.getLongVersionCode());
            ret.put("versionName", info.versionName);
        } catch (Throwable e) {
            ret.put("versionCode", 0);
            ret.put("versionName", "?");
        }
        call.resolve(ret);
    }

    @PluginMethod
    public void downloadAndInstall(PluginCall call) {
        String url = call.getString("url", "");
        if (url == null || url.isEmpty()) {
            call.reject("sem URL do APK");
            return;
        }
        new Thread(() -> {
            try {
                File apk = download(url);
                install(apk);
                JSObject ret = new JSObject();
                ret.put("ok", true);
                call.resolve(ret);
            } catch (Throwable e) {
                JSObject ev = new JSObject();
                ev.put("type", "error");
                ev.put("message", e.getMessage() != null ? e.getMessage() : "falha no download");
                notifyListeners("progress", ev);
                call.reject(e.getMessage() != null ? e.getMessage() : "falha no download");
            }
        }).start();
    }

    private File download(String url) throws Exception {
        String current = url;
        HttpURLConnection conn = null;
        for (int hop = 0; hop < 6; hop++) {
            conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setRequestProperty("User-Agent", "BUMBLEE BEE TV Updater");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null) throw new Exception("redirecionamento sem destino");
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            if (code != 200) throw new Exception("servidor respondeu " + code);
            break;
        }
        long total = conn.getContentLengthLong();
        File out = new File(getContext().getCacheDir(), "bee-tv-update.apk");
        try (InputStream in = conn.getInputStream();
             FileOutputStream fos = new FileOutputStream(out)) {
            byte[] buf = new byte[65536];
            long done = 0;
            int lastPct = -1;
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
                done += n;
                if (total > 0) {
                    int pct = (int) (done * 100 / total);
                    if (pct != lastPct) {
                        lastPct = pct;
                        JSObject ev = new JSObject();
                        ev.put("type", "progress");
                        ev.put("percent", pct);
                        notifyListeners("progress", ev);
                    }
                }
            }
        } finally {
            conn.disconnect();
        }
        if (out.length() < 1_000_000) throw new Exception("arquivo baixado parece incompleto");
        return out;
    }

    private void install(File apk) {
        Uri uri = FileProvider.getUriForFile(getContext(),
            getContext().getPackageName() + ".fileprovider", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivity(intent);
    }
}
