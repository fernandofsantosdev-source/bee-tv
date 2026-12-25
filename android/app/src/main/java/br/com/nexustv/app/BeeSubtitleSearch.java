package br.com.nexustv.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Busca automatica de legenda em portugues pelo titulo, via
 * OpenSubtitles classico (XML-RPC anonimo). Sem garantia: titulo sem
 * legenda em pt ou servico fora do ar devolve null e a tela oferece
 * arquivo/link. Roda fora da thread principal.
 */
public class BeeSubtitleSearch {
    public interface Callback {
        void onResult(File subtitleFile, String error);
    }

    private static final String API = "https://api.opensubtitles.org/xml-rpc";
    private static final String UA = "TemporaryUserAgent";

    public static void search(Context context, String rawTitle, Callback callback) {
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            File result = null;
            String error = null;
            try {
                result = doSearch(context, rawTitle);
                if (result == null) error = "Nenhuma legenda em português encontrada pra este título.";
            } catch (Exception e) {
                error = "A busca de legenda falhou agora. Tenta de novo ou carrega um arquivo .srt.";
            }
            File finalResult = result;
            String finalError = error;
            main.post(() -> callback.onResult(finalResult, finalError));
        }).start();
    }

    private static File doSearch(Context context, String rawTitle) throws Exception {
        String[] parts = cleanTitle(rawTitle);
        String query = parts[0];
        String season = parts[1];
        String episode = parts[2];
        if (query.isEmpty()) return null;

        String loginBody = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<methodCall><methodName>LogIn</methodName><params>"
            + "<param><value><string></string></value></param>"
            + "<param><value><string></string></value></param>"
            + "<param><value><string>pt</string></value></param>"
            + "<param><value><string>" + UA + "</string></value></param>"
            + "</params></methodCall>";
        String loginResponse = postXml(loginBody);
        String token = extract(loginResponse,
            "<name>token</name>\\s*<value><string>([^<]+)</string>");
        if (token == null) return null;

        StringBuilder searchBody = new StringBuilder();
        searchBody.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
            .append("<methodCall><methodName>SearchSubtitles</methodName><params>")
            .append("<param><value><string>").append(token).append("</string></value></param>")
            .append("<param><value><array><data><value><struct>")
            .append("<member><name>sublanguageid</name><value><string>pob</string></value></member>")
            .append("<member><name>query</name><value><string>")
            .append(escapeXml(query)).append("</string></value></member>");
        if (season != null) {
            searchBody.append("<member><name>season</name><value><string>")
                .append(season).append("</string></value></member>");
        }
        if (episode != null) {
            searchBody.append("<member><name>episode</name><value><string>")
                .append(episode).append("</string></value></member>");
        }
        searchBody.append("</struct></value></data></array></value></param>")
            .append("<param><value><struct>")
            .append("<member><name>limit</name><value><int>5</int></value></member>")
            .append("</struct></value></param>")
            .append("</params></methodCall>");
        String searchResponse = postXml(searchBody.toString());
        String downloadLink = extract(searchResponse,
            "<name>SubDownloadLink</name>\\s*<value><string>([^<]+)</string>");
        if (downloadLink == null) return null;
        downloadLink = downloadLink.replace("&amp;", "&");

        HttpURLConnection conn = (HttpURLConnection) new URL(downloadLink).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", UA);
        File out = new File(context.getCacheDir(),
            "legenda-" + System.currentTimeMillis() + ".srt");
        try (InputStream raw = conn.getInputStream();
             InputStream in = downloadLink.contains(".gz")
                 ? new GZIPInputStream(raw) : raw;
             OutputStream fileOut = new FileOutputStream(out)) {
            byte[] buffer = new byte[16384];
            int n;
            long total = 0;
            while ((n = in.read(buffer)) > 0) {
                fileOut.write(buffer, 0, n);
                total += n;
                if (total > 4_000_000) break;
            }
        } finally {
            conn.disconnect();
        }
        return out.length() > 100 ? out : null;
    }

    private static String postXml(String body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(API).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Content-Type", "text/xml; charset=UTF-8");
        conn.setRequestProperty("User-Agent", UA);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        conn.setRequestProperty("Content-Length", String.valueOf(bytes.length));
        try (OutputStream out = conn.getOutputStream()) {
            out.write(bytes);
        }
        StringBuilder response = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) response.append(line);
        } finally {
            conn.disconnect();
        }
        return response.toString();
    }

    private static String extract(String text, String regex) {
        if (text == null) return null;
        Matcher matcher = Pattern.compile(regex).matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String escapeXml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Limpa o titulo do painel pra busca: tira qualidade, ano e SxxExx. */
    private static String[] cleanTitle(String name) {
        String s = name == null ? "" : name;
        String season = null;
        String episode = null;
        Matcher ep = Pattern.compile("S(\\d{1,2})\\s*E(\\d{1,3})",
            Pattern.CASE_INSENSITIVE).matcher(s);
        if (ep.find()) {
            season = String.valueOf(Integer.parseInt(ep.group(1)));
            episode = String.valueOf(Integer.parseInt(ep.group(2)));
        }
        s = s.replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)", " ");
        s = s.replaceAll("(?i)\\b(4K|UHD|FHD|HD|SD|HEVC|H\\.?265|H\\.?264|X264|X265|"
            + "WEB-?DL|WEBRIP|BLURAY|BDRIP|HDRIP|DVDRIP|CAM|DUAL|DUBLADO|LEGENDADO|"
            + "NACIONAL|COMPLETO|1080P|720P|480P|2160P)\\b", " ");
        s = s.replaceAll("(?i)S\\d{1,2}\\s*E\\d{1,3}", " ");
        s = s.replaceAll("\\b(19|20)\\d{2}\\b", " ");
        s = s.replaceAll("[._|]+", " ").replaceAll("\\s+", " ").trim();
        return new String[]{s, season, episode};
    }
}
