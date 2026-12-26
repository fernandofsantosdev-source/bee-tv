package br.com.nexustv.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Atualizador automatico via GitHub Releases (home nativa).
 *
 * O app confere o version.json publico do repo bee-tv ao abrir a home
 * (no maximo a cada 6h, e sempre que o usuario pede em Configuracoes),
 * compara o versionCode e, havendo versao nova, a home mostra o aviso
 * com botao de atualizar. O download baixa o APK da release e abre o
 * instalador do Android por cima, mantendo conta, perfis e ajustes
 * (mesma chave de assinatura). O servidor LAN com PIN segue como
 * reserva no app classico.
 */
public final class BeeUpdater {

    public static final String VERSION_JSON_URL =
        "https://raw.githubusercontent.com/fernandofsantosdev-source/bee-tv/main/version.json";

    private static final String PREFS = "bee-updater";
    private static final long CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000;

    private BeeUpdater() {}

    public static final class Info {
        public final int versionCode;
        public final String versionName;
        public final String apkUrl;
        public final String notes;

        Info(int versionCode, String versionName, String apkUrl, String notes) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.apkUrl = apkUrl;
            this.notes = notes;
        }
    }

    public interface CheckListener {
        /** info != null: ha versao nova. erro != null: falhou a checagem. */
        void onResult(Info info, String erro);
    }

    public interface DownloadListener {
        void onProgress(int percent);
        void onDone(File apk);
        void onError(String message);
    }

    public static int currentVersionCode(Context ctx) {
        try {
            PackageInfo info = ctx.getPackageManager()
                .getPackageInfo(ctx.getPackageName(), 0);
            return (int) info.getLongVersionCode();
        } catch (Throwable e) {
            return 0;
        }
    }

    public static String currentVersionName(Context ctx) {
        try {
            PackageInfo info = ctx.getPackageManager()
                .getPackageInfo(ctx.getPackageName(), 0);
            return info.versionName != null ? info.versionName : "?";
        } catch (Throwable e) {
            return "?";
        }
    }

    /** Usuario tocou "Depois": nao avisa de novo dessa versao (manual ignora). */
    public static void skipVersion(Context ctx, int versionCode) {
        prefs(ctx).edit().putInt("skippedVersionCode", versionCode).apply();
    }

    /**
     * Checa o GitHub em segundo plano. manual=true ignora o intervalo de
     * 6h e a versao pulada (botao em Configuracoes).
     */
    public static void check(Activity activity, boolean manual, CheckListener listener) {
        SharedPreferences p = prefs(activity);
        long now = System.currentTimeMillis();
        if (!manual && now - p.getLong("lastCheck", 0) < CHECK_INTERVAL_MS) {
            return;
        }
        new Thread(() -> {
            try {
                String body = httpGet(VERSION_JSON_URL);
                JSONObject json = new JSONObject(body);
                int remoteCode = json.optInt("versionCode", 0);
                String remoteName = json.optString("versionName", "");
                String apkUrl = json.optString("apkUrl", "");
                String notes = json.optString("notes", "");
                p.edit().putLong("lastCheck", now).apply();
                boolean newer = remoteCode > currentVersionCode(activity)
                    && apkUrl.startsWith("https://");
                boolean skipped = !manual
                    && remoteCode == p.getInt("skippedVersionCode", -1);
                Info info = (newer && !skipped)
                    ? new Info(remoteCode, remoteName, apkUrl, notes) : null;
                activity.runOnUiThread(() -> listener.onResult(info, null));
            } catch (Throwable e) {
                String msg = e.getMessage() != null ? e.getMessage() : "sem rede";
                activity.runOnUiThread(() -> listener.onResult(null, msg));
            }
        }).start();
    }

    /** Baixa o APK da release com progresso (0-100; -1 = tamanho desconhecido). */
    public static void download(Activity activity, Info info, DownloadListener listener) {
        new Thread(() -> {
            try {
                File apk = downloadApk(activity, info.apkUrl, pct ->
                    activity.runOnUiThread(() -> listener.onProgress(pct)));
                activity.runOnUiThread(() -> listener.onDone(apk));
            } catch (Throwable e) {
                String msg = e.getMessage() != null ? e.getMessage() : "falha no download";
                activity.runOnUiThread(() -> listener.onError(msg));
            }
        }).start();
    }

    /**
     * Abre o instalador do Android. Se o app ainda nao tem permissao de
     * instalar, abre a tela de permissao e retorna false (o usuario libera
     * e toca em atualizar de novo; o APK ja baixado e reaproveitado).
     */
    public static boolean install(Activity activity, File apk) {
        if (Build.VERSION.SDK_INT >= 26
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(perm);
            return false;
        }
        Uri uri = FileProvider.getUriForFile(activity,
            activity.getPackageName() + ".fileprovider", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
        return true;
    }

    public static File downloadedApk(Context ctx) {
        return new File(ctx.getCacheDir(), "bee-tv-update.apk");
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private interface Progress { void onPercent(int pct); }

    private static String httpGet(String url) throws Exception {
        HttpURLConnection conn = openFollowingRedirects(url);
        try (InputStream in = conn.getInputStream();
             BufferedReader reader = new BufferedReader(
                 new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private static File downloadApk(Context ctx, String url, Progress progress)
            throws Exception {
        HttpURLConnection conn = openFollowingRedirects(url);
        long total = conn.getContentLengthLong();
        File out = downloadedApk(ctx);
        try (InputStream in = conn.getInputStream();
             FileOutputStream fos = new FileOutputStream(out)) {
            byte[] buf = new byte[65536];
            long done = 0;
            int lastPct = -2;
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
                done += n;
                int pct = total > 0 ? (int) (done * 100 / total) : -1;
                if (pct != lastPct) {
                    lastPct = pct;
                    progress.onPercent(pct);
                }
            }
        } finally {
            conn.disconnect();
        }
        if (out.length() < 1_000_000) {
            throw new Exception("arquivo baixado parece incompleto");
        }
        return out;
    }

    private static HttpURLConnection openFollowingRedirects(String url) throws Exception {
        String current = url;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setRequestProperty("User-Agent", "BUMBLEE BEE TV Updater");
            conn.setRequestProperty("Cache-Control", "no-cache");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null) throw new Exception("redirecionamento sem destino");
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            if (code != 200) {
                conn.disconnect();
                throw new Exception("servidor respondeu " + code);
            }
            return conn;
        }
        throw new Exception("redirecionamentos demais");
    }
}
