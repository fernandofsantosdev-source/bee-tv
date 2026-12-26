package br.com.nexustv.app;

import android.content.Context;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Sincronizacao nativa do conteudo: login Xtream/EZ/Fasto e lista M3U
 * direto no Android, sem WebView. Grava catalog.json/epg.json no mesmo
 * formato que o catalogo nativo ja le, preservando IDs pra favoritos e
 * historico continuarem valendo.
 */
public class BeeNativeSync {
    public interface Progress {
        void onProgress(String message);
        void onDone(boolean ok, String message, int live, int movies, int series);
    }

    public static void refreshAll(Context context, Progress progress) {
        List<BeeNativeStore.Source> sources = BeeNativeStore.sources(context);
        if (sources.isEmpty()) {
            progress.onDone(false,
                "Nenhuma conta salva ainda. Entra com Xtream ou M3U em Conta.",
                0, 0, 0);
            return;
        }
        sync(context, sources, progress);
    }

    public static void addXtream(Context context, String server, String username,
                                 String password, Progress progress) {
        BeeNativeStore.Source source = new BeeNativeStore.Source();
        source.id = "native-xtream-" + System.currentTimeMillis();
        source.type = "xtream";
        source.url = server.trim();
        source.username = username.trim();
        source.password = password.trim();
        List<BeeNativeStore.Source> sources = BeeNativeStore.sources(context);
        sources.add(source);
        sync(context, sources, progress);
    }

    public static void addM3u(Context context, String playlistUrl, Progress progress) {
        BeeNativeStore.Source source = new BeeNativeStore.Source();
        source.id = "native-m3u-" + System.currentTimeMillis();
        source.type = "m3u";
        source.url = playlistUrl.trim();
        List<BeeNativeStore.Source> sources = BeeNativeStore.sources(context);
        sources.add(source);
        sync(context, sources, progress);
    }

    private static void sync(Context context, List<BeeNativeStore.Source> sources,
                             Progress progress) {
        new Thread(() -> {
            try {
                List<JSONObject> allItems = new ArrayList<>();
                Map<String, List<String[]>> epg = new HashMap<>();
                List<BeeNativeStore.Source> okSources = new ArrayList<>();
                String lastError = null;

                for (BeeNativeStore.Source source : sources) {
                    try {
                        if (source.type != null
                                && source.type.toLowerCase(Locale.ROOT).contains("m3u")) {
                            progress.onProgress("Baixando lista M3U…");
                            allItems.addAll(loadM3u(source));
                        } else {
                            progress.onProgress("Conectando no painel…");
                            allItems.addAll(loadXtream(source, progress));
                            // Guia fica pra DEPOIS de gravar o catalogo:
                            // canal nao espera o xmltv inteiro baixar.
                        }
                        okSources.add(source);
                    } catch (Exception e) {
                        lastError = e.getMessage();
                    }
                }

                if (allItems.isEmpty()) {
                    throw new Exception(lastError != null ? lastError
                        : "Nenhum conteúdo voltou do painel.");
                }

                List<JSONObject> deduped = dedupe(allItems);
                JSONObject old = BeeNativeStore.catalogJson(context);
                JSONObject root = new JSONObject();
                JSONArray items = new JSONArray();
                int live = 0, movies = 0, series = 0;
                for (JSONObject item : deduped) {
                    items.put(item);
                    String kind = item.optString("kind");
                    if ("live".equals(kind)) live++;
                    else if ("movie".equals(kind)) movies++;
                    else if ("series".equals(kind)) series++;
                }
                root.put("items", items);
                JSONArray sourcesJson = new JSONArray();
                for (BeeNativeStore.Source source : okSources) {
                    sourcesJson.put(source.toJson());
                }
                root.put("sources", sourcesJson);
                if (old.has("history")) root.put("history", old.optJSONArray("history"));
                root.put("theme", BeeTheme.id(context));
                BeeNativeStore.write(context, "catalog.json", root.toString());
                BeeNativeStore.writeCounts(context, live, movies, series,
                    okSources.size());
                int doneLive = live, doneMovies = movies, doneSeries = series;
                post(progress, true,
                    "Conteúdo atualizado: " + live + " canais, " + movies
                        + " filmes e " + series + " séries. Guia baixando em segundo plano.",
                    doneLive, doneMovies, doneSeries);
                // Agora sim o guia, sem segurar os canais.
                for (BeeNativeStore.Source source : okSources) {
                    try {
                        if (source.type == null
                                || !source.type.toLowerCase(Locale.ROOT).contains("m3u")) {
                            mergeEpg(epg, loadEpg(source, allItems));
                        }
                    } catch (Exception ignored) {}
                }
                if (!epg.isEmpty()) {
                    JSONObject epgRoot = new JSONObject();
                    for (Map.Entry<String, List<String[]>> entry : epg.entrySet()) {
                        JSONArray programs = new JSONArray();
                        for (String[] program : entry.getValue()) {
                            JSONArray row = new JSONArray();
                            row.put(program[0]);
                            row.put(Long.parseLong(program[1]));
                            row.put(Long.parseLong(program[2]));
                            programs.put(row);
                        }
                        epgRoot.put(entry.getKey(), programs);
                    }
                    BeeNativeStore.write(context, "epg.json", epgRoot.toString());
                }
                // onDone ja foi avisado logo apos gravar o catalogo.
            } catch (Exception e) {
                post(progress, false,
                    e.getMessage() != null ? e.getMessage()
                        : "Não consegui atualizar o conteúdo agora.",
                    0, 0, 0);
            }
        }).start();
    }

    private static void post(Progress progress, boolean ok, String message,
                             int live, int movies, int series) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(
            () -> progress.onDone(ok, message, live, movies, series));
    }

    // ---------------- Xtream / EZServer / FastoCloud ----------------
    private static String normalizeServer(String server) {
        String s = server == null ? "" : server.trim();
        s = s.replaceAll("(?i)/(player_api|get|xmltv)\\.php.*$", "");
        s = s.replaceAll("\\?.*$", "").replaceAll("/+$", "");
        if (!s.matches("(?i)^https?://.*")) s = "http://" + s;
        return s;
    }

    private static List<String> serverCandidates(String server) {
        String base = normalizeServer(server);
        List<String> out = new ArrayList<>();
        out.add(base);
        try {
            URL url = new URL(base);
            String flipped = ("https".equals(url.getProtocol()) ? "http" : "https")
                + "://" + url.getHost()
                + (url.getPort() > 0 ? ":" + url.getPort() : "")
                + url.getPath();
            out.add(flipped.replaceAll("/+$", ""));
            if (url.getPort() <= 0) {
                for (int port : new int[]{8080, 8880, 25461}) {
                    out.add("http://" + url.getHost() + ":" + port + url.getPath());
                }
            }
        } catch (Exception ignored) {}
        return new ArrayList<>(new java.util.LinkedHashSet<>(out));
    }

    private static String apiUrl(String base, BeeNativeStore.Source source,
                                 String action) throws Exception {
        StringBuilder url = new StringBuilder(base)
            .append("/player_api.php?username=")
            .append(URLEncoder.encode(source.username.trim(), "UTF-8"))
            .append("&password=")
            .append(URLEncoder.encode(source.password.trim(), "UTF-8"));
        if (action != null) url.append("&action=").append(action);
        return url.toString();
    }

    private static String streamUrl(String base, BeeNativeStore.Source source,
                                    String kind, String id, String ext) throws Exception {
        return base + "/" + kind + "/"
            + URLEncoder.encode(source.username.trim(), "UTF-8") + "/"
            + URLEncoder.encode(source.password.trim(), "UTF-8") + "/"
            + id + "." + ext;
    }

    private static List<JSONObject> loadXtream(BeeNativeStore.Source source,
                                               Progress progress) throws Exception {
        String workingBase = null;
        Exception lastError = null;
        for (String candidate : serverCandidates(source.url)) {
            try {
                JSONObject info = new JSONObject(httpGet(apiUrl(candidate, source, null), 7000));
                JSONObject user = info.optJSONObject("user_info");
                Object auth = user != null ? user.opt("auth") : null;
                if (!"1".equals(String.valueOf(auth)) && !"true".equals(String.valueOf(auth))) {
                    throw new Exception("Usuário ou senha inválidos. Confira os dados da conta.");
                }
                workingBase = candidate;
                break;
            } catch (Exception e) {
                if (e.getMessage() != null && e.getMessage().contains("inválidos")) throw e;
                lastError = e;
            }
        }
        if (workingBase == null) {
            throw new Exception("Não consegui conectar no servidor. Confira endereço e porta."
                + (lastError != null && lastError.getMessage() != null
                    ? " (" + lastError.getMessage() + ")" : ""));
        }
        source.url = workingBase;
        String base = workingBase;

        Map<String, String> liveCats = categories(base, source, "get_live_categories");
        Map<String, String> vodCats = categories(base, source, "get_vod_categories");
        Map<String, String> seriesCats = categories(base, source, "get_series_categories");

        List<JSONObject> items = new ArrayList<>();
        progress.onProgress("Baixando canais ao vivo…");
        JSONArray live = catalogArray(base, source, "get_live_streams");
        for (int i = 0; i < live.length(); i++) {
            JSONObject s = live.optJSONObject(i);
            if (s == null) continue;
            String streamId = s.optString("stream_id");
            JSONObject item = baseItem(source.id + ":live:" + streamId, "live",
                s.optString("name"),
                streamUrl(base, source, "live", streamId, "m3u8"),
                s.optString("stream_icon"),
                valueOr(liveCats.get(s.optString("category_id")), "TV ao vivo"),
                source.id);
            item.put("tvgId", s.optString("epg_channel_id"));
            items.add(item);
        }
        progress.onProgress("Baixando filmes (" + live.length() + " canais prontos)…");
        JSONArray vod = catalogArray(base, source, "get_vod_streams");
        for (int i = 0; i < vod.length(); i++) {
            JSONObject s = vod.optJSONObject(i);
            if (s == null) continue;
            String streamId = s.optString("stream_id");
            String ext = valueOr(s.optString("container_extension"), "mp4");
            JSONObject item = baseItem(source.id + ":movie:" + streamId, "movie",
                s.optString("name"),
                streamUrl(base, source, "movie", streamId, ext),
                s.optString("stream_icon"),
                valueOr(vodCats.get(s.optString("category_id")), "Filmes"),
                source.id);
            item.put("rating", s.optString("rating"));
            items.add(item);
        }
        progress.onProgress("Baixando séries (" + vod.length() + " filmes prontos)…");
        JSONArray series = catalogArray(base, source, "get_series");
        for (int i = 0; i < series.length(); i++) {
            JSONObject s = series.optJSONObject(i);
            if (s == null) continue;
            String seriesId = s.optString("series_id");
            JSONObject item = baseItem(source.id + ":series:" + seriesId, "series",
                s.optString("name"), "", s.optString("cover"),
                valueOr(seriesCats.get(s.optString("category_id")), "Séries"),
                source.id);
            item.put("description", s.optString("plot"));
            String release = s.optString("releaseDate");
            item.put("year", release.length() >= 4 ? release.substring(0, 4) : "");
            item.put("rating", s.optString("rating"));
            item.put("seriesId", seriesId);
            items.add(item);
        }
        if (items.isEmpty()) {
            throw new Exception("Conexão válida, mas nenhum conteúdo voltou do painel.");
        }
        return items;
    }

    private static JSONObject baseItem(String id, String kind, String name, String url,
                                       String logo, String category, String sourceId)
            throws Exception {
        JSONObject item = new JSONObject();
        item.put("id", id);
        item.put("kind", kind);
        item.put("name", name != null ? name : "");
        item.put("url", url != null ? url : "");
        item.put("logo", logo != null ? logo : "");
        item.put("category", category != null ? category : "Sem categoria");
        item.put("tvgId", "");
        item.put("year", "");
        item.put("rating", "");
        item.put("description", "");
        item.put("sourceId", sourceId);
        item.put("seriesId", "");
        return item;
    }

    private static String valueOr(String value, String fallback) {
        return value != null && !value.isEmpty() && !"null".equals(value) ? value : fallback;
    }

    private static Map<String, String> categories(String base, BeeNativeStore.Source source,
                                                  String action) {
        Map<String, String> out = new HashMap<>();
        try {
            JSONArray arr = new JSONArray(httpGet(apiUrl(base, source, action), 30000));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    out.put(o.optString("category_id"), o.optString("category_name"));
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static JSONArray catalogArray(String base, BeeNativeStore.Source source,
                                          String action) {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                JSONArray arr = new JSONArray(httpGet(apiUrl(base, source, action), 120000));
                if (arr.length() > 0 || attempt == 2) return arr;
            } catch (Exception ignored) {}
            try { Thread.sleep(800L * (attempt + 1)); } catch (Exception ignored) {}
        }
        return new JSONArray();
    }

    // ---------------- M3U ----------------
    private static List<JSONObject> loadM3u(BeeNativeStore.Source source) throws Exception {
        String url = source.url.trim();
        if (!url.matches("(?i)^https?://.*")) url = "http://" + url;
        String text = httpGet(url, 60000);
        if (!text.contains("#EXTM3U") && !text.contains("#EXTINF")) {
            throw new Exception("Esse endereço não retornou uma lista M3U válida.");
        }
        List<JSONObject> items = new ArrayList<>();
        String pendingName = null;
        String pendingLogo = "";
        String pendingTvg = "";
        String pendingCategory = "Sem categoria";
        for (String rawLine : text.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF")) {
                int comma = line.lastIndexOf(',');
                pendingName = comma >= 0 ? line.substring(comma + 1).trim() : "Sem nome";
                pendingLogo = attr(line, "tvg-logo");
                pendingTvg = attr(line, "tvg-id");
                pendingCategory = valueOr(attr(line, "group-title"), "Sem categoria");
            } else if (line.startsWith("#")) {
                continue;
            } else if (line.matches("(?i)^(https?|rtmp|rtsp)://.*")) {
                String name = pendingName != null && !pendingName.isEmpty()
                    ? pendingName : "Canal " + (items.size() + 1);
                String kind = classify(name, pendingCategory, line);
                JSONObject item = baseItem(
                    source.id + ":" + items.size() + ":" + name, kind, name, line,
                    pendingLogo, pendingCategory, source.id);
                item.put("tvgId", pendingTvg);
                items.add(item);
                pendingName = null;
                pendingLogo = "";
                pendingTvg = "";
                pendingCategory = "Sem categoria";
            }
        }
        if (items.isEmpty()) throw new Exception("Nenhum canal válido na lista M3U.");
        return items;
    }

    private static String attr(String line, String key) {
        Matcher matcher = Pattern.compile(key + "=\"([^\"]*)\"",
            Pattern.CASE_INSENSITIVE).matcher(line);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private static String classify(String name, String group, String url) {
        String g = (group + " " + name).toLowerCase(Locale.ROOT);
        if (Pattern.compile("\\b(filmes?|movies?|vod|cinema)\\b").matcher(g).find()) {
            return "movie";
        }
        if (Pattern.compile("\\b(séries?|series|temporada|season)\\b").matcher(g).find()
                || Pattern.compile("s\\d{1,2}\\s*e\\d{1,3}",
                    Pattern.CASE_INSENSITIVE).matcher(name).find()) {
            return "series";
        }
        if (Pattern.compile("\\.(mp4|mkv|avi|mov)(\\?|$)",
                Pattern.CASE_INSENSITIVE).matcher(url).find()) {
            return "movie";
        }
        return "live";
    }

    // ---------------- EPG XMLTV ----------------
    private static Map<String, List<String[]>> loadEpg(BeeNativeStore.Source source,
                                                       List<JSONObject> items) {
        Map<String, List<String[]>> out = new HashMap<>();
        try {
            Set<String> wanted = new HashSet<>();
            for (JSONObject item : items) {
                String tvgId = item.optString("tvgId");
                if (!tvgId.isEmpty()) wanted.add(tvgId);
            }
            if (wanted.isEmpty()) return out;
            String url = normalizeServer(source.url) + "/xmltv.php?username="
                + URLEncoder.encode(source.username.trim(), "UTF-8")
                + "&password=" + URLEncoder.encode(source.password.trim(), "UTF-8");
            HttpURLConnection conn = open(url, 20000, 120000);
            long now = System.currentTimeMillis();
            long from = now - 30L * 60 * 1000;
            long to = now + 12L * 60 * 60 * 1000;
            try (InputStream raw = conn.getInputStream();
                 InputStream in = "gzip".equalsIgnoreCase(conn.getContentEncoding())
                     ? new GZIPInputStream(raw) : raw) {
                XmlPullParser parser = Xml.newPullParser();
                parser.setInput(in, null);
                String channel = null;
                long start = 0, stop = 0;
                String title = null;
                int event = parser.getEventType();
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        String tag = parser.getName();
                        if ("programme".equals(tag)) {
                            channel = parser.getAttributeValue(null, "channel");
                            start = parseXmltvDate(parser.getAttributeValue(null, "start"));
                            stop = parseXmltvDate(parser.getAttributeValue(null, "stop"));
                            title = null;
                        } else if ("title".equals(tag) && channel != null
                                && wanted.contains(channel)) {
                            title = parser.nextText();
                        }
                    } else if (event == XmlPullParser.END_TAG
                            && "programme".equals(parser.getName())) {
                        if (channel != null && wanted.contains(channel) && title != null
                                && stop > from && start < to) {
                            out.computeIfAbsent(channel, k -> new ArrayList<>())
                                .add(new String[]{title, String.valueOf(start),
                                    String.valueOf(stop)});
                        }
                        channel = null;
                    }
                    event = parser.next();
                }
            } finally {
                conn.disconnect();
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static long parseXmltvDate(String value) {
        if (value == null) return 0;
        try {
            String digits = value.replaceAll("[^0-9]", "");
            if (digits.length() < 14) return 0;
            SimpleDateFormat format = new SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date date = format.parse(digits.substring(0, 14));
            long millis = date != null ? date.getTime() : 0;
            Matcher offset = Pattern.compile("([+-]\\d{4})\\s*$").matcher(value.trim());
            if (offset.find()) {
                String sign = offset.group(1).substring(0, 1);
                int hours = Integer.parseInt(offset.group(1).substring(1, 3));
                int minutes = Integer.parseInt(offset.group(1).substring(3, 5));
                long shift = (hours * 60L + minutes) * 60L * 1000L;
                millis += "+".equals(sign) ? -shift : shift;
            }
            return millis;
        } catch (Exception e) {
            return 0;
        }
    }

    private static void mergeEpg(Map<String, List<String[]>> target,
                                 Map<String, List<String[]>> extra) {
        for (Map.Entry<String, List<String[]>> entry : extra.entrySet()) {
            target.computeIfAbsent(entry.getKey(), k -> new ArrayList<>())
                .addAll(entry.getValue());
        }
    }

    // ---------------- Dedupe juntando listas ----------------
    private static List<JSONObject> dedupe(List<JSONObject> items) {
        Map<String, JSONObject> byKey = new LinkedHashMap<>();
        Map<String, List<JSONObject>> group = new LinkedHashMap<>();
        for (JSONObject item : items) {
            String key = item.optString("kind") + "|" + normalizeName(item.optString("name"))
                + "|" + item.optString("year");
            group.computeIfAbsent(key, k -> new ArrayList<>()).add(item);
            JSONObject existing = byKey.get(key);
            if (existing == null
                    || qualityScore(item) > qualityScore(existing)) {
                byKey.put(key, item);
            }
        }
        // O canal continua um so na lista, mas guarda todas as copias
        // (FHD/HD/SD/reserva) pra pessoa escolher a qualidade no player.
        for (Map.Entry<String, JSONObject> e : byKey.entrySet()) {
            JSONObject winner = e.getValue();
            if (!"live".equals(winner.optString("kind"))) continue;
            List<JSONObject> copies = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (JSONObject c : group.get(e.getKey())) {
                if (seen.add(c.optString("url"))) copies.add(c);
            }
            if (copies.size() < 2) continue;
            copies.sort((a, b) -> qualityScore(b) - qualityScore(a));
            JSONArray arr = new JSONArray();
            for (JSONObject c : copies) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("label", copyLabel(c.optString("name")));
                    o.put("url", c.optString("url"));
                    arr.put(o);
                } catch (Exception ignored) {}
            }
            try { winner.put("copies", arr); } catch (Exception ignored) {}
        }
        return new ArrayList<>(byKey.values());
    }

    private static String copyLabel(String name) {
        String n = name.toUpperCase(Locale.ROOT);
        String base;
        if (n.contains("4K") || n.contains("UHD") || n.contains("2160")) base = "4K";
        else if (n.contains("FHD") || n.contains("1080")) base = "FHD";
        else if (n.contains(" HD") || n.contains("720")) base = "HD";
        else if (n.contains(" SD") || n.contains("480")) base = "SD";
        else base = "Padrão";
        if (n.contains("ALTER") || n.contains("RESERVA") || n.contains("BACKUP")) {
            base += " reserva";
        }
        return base;
    }

    private static String normalizeName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        n = n.replaceAll("\\b(4k|uhd|fhd|hd|sd|1080p|720p|480p|2160p|hevc|h\\.?265|h\\.?264|alter|alternativo|reserva|backup)\\b", " ");
        n = n.replaceAll("[^a-z0-9à-ÿ]+", " ").replaceAll("\\s+", " ").trim();
        return n;
    }

    private static int qualityScore(JSONObject item) {
        String name = item.optString("name").toUpperCase(Locale.ROOT);
        boolean live = "live".equals(item.optString("kind"));
        if (name.contains("4K") || name.contains("UHD") || name.contains("2160")) {
            return live ? 2 : 5;
        }
        if (name.contains("FHD") || name.contains("1080")) return live ? 5 : 4;
        if (name.contains(" HD") || name.contains("720")) return live ? 4 : 3;
        if (name.contains(" SD") || name.contains("480")) return 1;
        return 2;
    }

    // ---------------- HTTP ----------------
    private static HttpURLConnection open(String url, int connectMs, int readMs)
            throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(connectMs);
        conn.setReadTimeout(readMs);
        conn.setRequestProperty("User-Agent", "BUMBLEE BEE TV (Android)");
        conn.setRequestProperty("Accept-Encoding", "gzip");
        conn.setInstanceFollowRedirects(true);
        return conn;
    }

    private static String httpGet(String url, int timeoutMs) throws Exception {
        HttpURLConnection conn = open(url, Math.min(timeoutMs, 20000), timeoutMs);
        try {
            int status = conn.getResponseCode();
            InputStream raw = status >= 200 && status < 300
                ? conn.getInputStream() : conn.getErrorStream();
            if (raw == null) throw new Exception("Servidor respondeu HTTP " + status + ".");
            StringBuilder sb = new StringBuilder();
            try (InputStream in = "gzip".equalsIgnoreCase(conn.getContentEncoding())
                    ? new GZIPInputStream(raw) : raw;
                 BufferedReader reader = new BufferedReader(
                     new InputStreamReader(in, StandardCharsets.UTF_8))) {
                char[] buffer = new char[32768];
                int n;
                while ((n = reader.read(buffer)) > 0) sb.append(buffer, 0, n);
            }
            if (status < 200 || status >= 300) {
                throw new Exception("Servidor respondeu HTTP " + status
                    + ". Confira endereço e porta.");
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }
}
