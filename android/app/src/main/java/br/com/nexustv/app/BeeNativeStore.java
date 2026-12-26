package br.com.nexustv.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Arquivos internos do app nativo. O catalogo/guia/favoritos/historico
 * moram em JSON no armazenamento privado; a home nativa le daqui sem
 * precisar abrir a WebView.
 */
public class BeeNativeStore {
    public static class Source {
        public String id = "";
        public String type = "";
        public String url = "";
        public String username = "";
        public String password = "";
        public String label = "";

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("type", type);
            o.put("url", url);
            o.put("username", username);
            o.put("password", password);
            o.put("label", label);
            return o;
        }
    }

    public static class Item {
        public String id = "";
        public String kind = "";
        public String name = "";
        public String url = "";
        public String logo = "";
        public String category = "";
        public String tvgId = "";
    }

    public static class Snapshot {
        public int live;
        public int movies;
        public int series;
        public int favorites;
        public int history;
        public String theme = "";
        public List<Source> sources = new ArrayList<>();
        public int sourceCount;
        public List<Item> liveItems = new ArrayList<>();
        public Map<String, List<String[]>> epg = new HashMap<>();

        public int total() {
            return live + movies + series;
        }
    }


    // ---- Catalogo cifrado em repouso (AES-GCM, chave no AndroidKeyStore).
    // As URLs dos itens carregam usuario/senha do painel; catalog.json em
    // texto puro vazava a conta pra quem pegasse o arquivo/backup.
    private static final String ENC_PREFIX = "BEE1:";

    private static synchronized javax.crypto.SecretKey secretKey() throws Exception {
        java.security.KeyStore ks =
            java.security.KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias("bee-catalog")) {
            android.security.keystore.KeyGenParameterSpec spec =
                new android.security.keystore.KeyGenParameterSpec.Builder(
                    "bee-catalog",
                    android.security.keystore.KeyProperties.PURPOSE_ENCRYPT
                        | android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(
                        android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(
                        android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build();
            javax.crypto.KeyGenerator gen = javax.crypto.KeyGenerator
                .getInstance(
                    android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
                    "AndroidKeyStore");
            gen.init(spec);
            gen.generateKey();
        }
        return (javax.crypto.SecretKey) ks.getKey("bee-catalog", null);
    }

    public static String encryptCatalog(String plain) {
        try {
            javax.crypto.Cipher cipher =
                javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            byte[] iv = new byte[12];
            new java.security.SecureRandom().nextBytes(iv);
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, secretKey(),
                new javax.crypto.spec.GCMParameterSpec(128, iv));
            byte[] data = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[1 + iv.length + data.length];
            all[0] = (byte) iv.length;
            System.arraycopy(iv, 0, all, 1, iv.length);
            System.arraycopy(data, 0, all, 1 + iv.length, data.length);
            return ENC_PREFIX + android.util.Base64.encodeToString(
                all, android.util.Base64.NO_WRAP);
        } catch (Exception e) {
            android.util.Log.e("BeeStore", "encryptCatalog falhou", e);
            return plain;
        }
    }

    public static String decryptCatalog(String stored) {
        if (stored == null || !stored.startsWith(ENC_PREFIX)) return stored;
        try {
            byte[] all = android.util.Base64.decode(
                stored.substring(ENC_PREFIX.length()),
                android.util.Base64.NO_WRAP);
            // Formato novo: [tamIV][IV][dados]. Antigo: IV de 12 ou 16.
            int[][] attempts = (all.length > 1 && all[0] == 12)
                ? new int[][]{{1, 12}, {0, 12}}
                : new int[][]{{0, 12}};
            Exception last = null;
            for (int[] attempt : attempts) {
                int offset = attempt[0];
                int ivLen = attempt[1];
                try {
                    byte[] iv = java.util.Arrays.copyOfRange(
                        all, offset, offset + ivLen);
                    javax.crypto.Cipher cipher =
                        javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(javax.crypto.Cipher.DECRYPT_MODE, secretKey(),
                        new javax.crypto.spec.GCMParameterSpec(128, iv));
                    byte[] data = cipher.doFinal(
                        all, offset + ivLen, all.length - offset - ivLen);
                    return new String(data, StandardCharsets.UTF_8);
                } catch (Exception e) {
                    last = e;
                }
            }
            android.util.Log.e("BeeStore", "decryptCatalog falhou", last);
            return null;
        } catch (Exception e) {
            android.util.Log.e("BeeStore", "decryptCatalog falhou", e);
            return null;
        }
    }

    /** Migra catalogo antigo em texto puro pra cifrado, em segundo plano. */
    public static void migrateCatalogEncryption(Context context) {
        new Thread(() -> {
            try {
                File file = new File(context.getFilesDir(), "catalog.json");
                if (!file.exists()) return;
                // Ja cifrado: nao toca no arquivo (reescrever toda abertura
                // invalidava o cache e forcava reparse da lista inteira).
                try (FileInputStream in = new FileInputStream(file)) {
                    byte[] head = new byte[4];
                    int n = in.read(head);
                    if (n == 4 && "BEE1".equals(
                            new String(head, StandardCharsets.UTF_8))) return;
                }
                String raw = read(context, "catalog.json");
                if (raw != null && !raw.trim().isEmpty()
                        && !"{}".equals(raw.trim())) {
                    // Backup em texto puro ate confirmar que o cifrado le.
                    write(context, "catalog-backup.json", raw);
                    write(context, "catalog.json", raw);
                    String check = read(context, "catalog.json");
                    if (raw.equals(check)) {
                        new File(context.getFilesDir(),
                            "catalog-backup.json").delete();
                    } else {
                        android.util.Log.e("BeeStore",
                            "migracao nao verificou; restaurando backup");
                        write(context, "catalog.json", raw);
                    }
                }
            } catch (Exception ignored) {}
        }, "bee-migrate-catalog").start();
    }

    public static String read(Context context, String name) {
        try {
            File file = new File(context.getFilesDir(), name);
            if (!file.exists()) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), StandardCharsets.UTF_8))) {
                char[] buffer = new char[16384];
                int n;
                while ((n = reader.read(buffer)) > 0) sb.append(buffer, 0, n);
            }
            String text = sb.toString();
            if ("catalog.json".equals(name)) {
                String plain = decryptCatalog(text);
                if (plain == null) {
                    String backup = read(context, "catalog-backup.json");
                    if (backup != null) return backup;
                }
                return plain;
            }
            return text;
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    public static void writeCounts(Context context, int live, int movies,
                                   int series, int sources) {
        try {
            JSONObject o = new JSONObject();
            o.put("live", live); o.put("movies", movies);
            o.put("series", series); o.put("sources", sources);
            write(context, "counts.json", o.toString());
        } catch (Exception ignored) {}
    }

    private static List<Source> cachedSources = null;
    private static long cachedSourcesStamp = -1L;

    public static void write(Context context, String name, String content) throws Exception {
        if ("catalog.json".equals(name)) {
            cachedSources = null;
            cachedSourcesStamp = -1L;
        }
        String stored = "catalog.json".equals(name)
            ? encryptCatalog(content) : content;
        File file = new File(context.getFilesDir(), name);
        File tmp = new File(context.getFilesDir(), name + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(stored.getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(file)) {
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(stored.getBytes(StandardCharsets.UTF_8));
            }
            tmp.delete();
        }
    }

    public static JSONObject catalogJson(Context context) {
        try {
            String raw = read(context, "catalog.json");
            return raw != null ? new JSONObject(raw) : new JSONObject();
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /**
     * Fontes sem interpretar o catalogo inteiro: recorta so o array
     * "sources" do texto e guarda em cache. Abrir a tela Conta nao
     * pode custar ler 34 mil itens.
     */
    public static List<Source> sources(Context context) {
        try {
            File file = new File(context.getFilesDir(), "catalog.json");
            if (!file.exists()) return new ArrayList<>();
            long stamp = file.lastModified() ^ (file.length() << 1);
            if (cachedSources != null && stamp == cachedSourcesStamp) {
                return new ArrayList<>(cachedSources);
            }
            String raw = read(context, "catalog.json");
            List<Source> out = new ArrayList<>();
            if (raw != null) {
                String arrayText = extractArray(raw, "sources");
                JSONArray arr = arrayText != null
                    ? new JSONArray(arrayText)
                    : new JSONObject(raw).optJSONArray("sources");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        Source source = new Source();
                        source.id = o.optString("id");
                        source.type = o.optString("type");
                        source.url = o.optString("url");
                        source.username = o.optString("username");
                        source.password = o.optString("password");
                        source.label = o.optString("label");
                        out.add(source);
                    }
                }
            }
            cachedSources = out;
            cachedSourcesStamp = stamp;
            return new ArrayList<>(out);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** Recorta o array JSON de uma chave sem parsear o arquivo todo. */
    private static String extractArray(String raw, String key) {
        int keyAt = raw.indexOf("\"" + key + "\"");
        if (keyAt < 0) return null;
        int start = raw.indexOf('[', keyAt);
        if (start < 0) return null;
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') inString = true;
            else if (c == '[' || c == '{') depth++;
            else if (c == ']' || c == '}') {
                depth--;
                if (depth == 0) return raw.substring(start, i + 1);
            }
        }
        return null;
    }

    private static int countOccurrences(String raw, String needle) {
        int count = 0;
        int at = 0;
        while ((at = raw.indexOf(needle, at)) >= 0) {
            count++;
            at += needle.length();
        }
        return count;
    }

    public static Snapshot snapshot(Context context, boolean withLiveAndEpg) {
        Snapshot snap = new Snapshot();
        if (!withLiveAndEpg) {
            try {
                String countsRaw = read(context, "counts.json");
                if (countsRaw != null) {
                    JSONObject c = new JSONObject(countsRaw);
                    snap.live = c.optInt("live");
                    snap.movies = c.optInt("movies");
                    snap.series = c.optInt("series");
                    snap.sourceCount = c.optInt("sources");
                }
            } catch (Exception ignored) {}
            if (snap.live + snap.movies + snap.series > 0) {
                try {
                    String favRaw = read(context, "favorites.json");
                    if (favRaw != null) snap.favorites = new JSONArray(favRaw).length();
                    String histRaw = read(context, "history.json");
                    if (histRaw != null) snap.history = new JSONArray(histRaw).length();
                } catch (Exception ignored) {}
                return snap;
            }
            try {
                String raw = read(context, "catalog.json");
                if (raw != null) {
                    snap.live = countOccurrences(raw, "\"kind\":\"live\"");
                    snap.movies = countOccurrences(raw, "\"kind\":\"movie\"");
                    snap.series = countOccurrences(raw, "\"kind\":\"series\"");
                    String history = extractArray(raw, "history");
                    if (history != null) {
                        snap.history = new JSONArray(history).length();
                    }
                }
                snap.sources = sources(context);
                snap.sourceCount = snap.sources.size();
                if (snap.live + snap.movies + snap.series > 0) {
                    writeCounts(context, snap.live, snap.movies,
                        snap.series, snap.sourceCount);
                }
            } catch (Exception | OutOfMemoryError ignored) {}
            try {
                String favRaw = read(context, "favorites.json");
                if (favRaw != null) snap.favorites = new JSONArray(favRaw).length();
                String histRaw = read(context, "history.json");
                if (histRaw != null) {
                    snap.history = Math.max(snap.history,
                        new JSONArray(histRaw).length());
                }
            } catch (Exception ignored) {}
            return snap;
        }
        try {
            JSONObject root = catalogJson(context);
            snap.theme = root.optString("theme");
            JSONArray items = root.optJSONArray("items");
            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject o = items.optJSONObject(i);
                    if (o == null) continue;
                    String kind = o.optString("kind");
                    if ("live".equals(kind)) {
                        snap.live++;
                        if (withLiveAndEpg) {
                            Item item = new Item();
                            item.id = o.optString("id");
                            item.kind = kind;
                            item.name = o.optString("name");
                            item.url = o.optString("url");
                            item.logo = o.optString("logo");
                            item.category = o.optString("category");
                            item.tvgId = o.optString("tvgId");
                            snap.liveItems.add(item);
                        }
                    } else if ("movie".equals(kind)) {
                        snap.movies++;
                    } else if ("series".equals(kind)) {
                        snap.series++;
                    }
                }
            }
            JSONArray sources = root.optJSONArray("sources");
            if (sources != null) {
                for (int i = 0; i < sources.length(); i++) {
                    JSONObject o = sources.optJSONObject(i);
                    if (o == null) continue;
                    Source source = new Source();
                    source.id = o.optString("id");
                    source.type = o.optString("type");
                    source.url = o.optString("url");
                    source.username = o.optString("username");
                    source.password = o.optString("password");
            source.label = o.optString("label");
                    snap.sources.add(source);
                }
            }
            JSONArray history = root.optJSONArray("history");
            if (history != null) snap.history = history.length();
        } catch (Exception ignored) {}

        try {
            String favRaw = read(context, "favorites.json");
            if (favRaw != null) snap.favorites = new JSONArray(favRaw).length();
            String histRaw = read(context, "history.json");
            if (histRaw != null) {
                snap.history = Math.max(snap.history, new JSONArray(histRaw).length());
            }
        } catch (Exception ignored) {}

        if (withLiveAndEpg) {
            try {
                String epgRaw = read(context, "epg.json");
                if (epgRaw != null) {
                    JSONObject root = new JSONObject(epgRaw);
                    JSONArray names = root.names();
                    if (names != null) {
                        for (int i = 0; i < names.length(); i++) {
                            String key = names.optString(i);
                            JSONArray programs = root.optJSONArray(key);
                            if (programs == null) continue;
                            List<String[]> list = new ArrayList<>();
                            for (int j = 0; j < programs.length(); j++) {
                                JSONArray p = programs.optJSONArray(j);
                                if (p != null && p.length() >= 3) {
                                    list.add(new String[]{p.optString(0),
                                        String.valueOf(p.optLong(1)),
                                        String.valueOf(p.optLong(2))});
                                }
                            }
                            snap.epg.put(key, list);
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        return snap;
    }

    public static Set<String> favoriteIds(Context context) {
        Set<String> out = new HashSet<>();
        try {
            String raw = read(context, "favorites.json");
            if (raw != null) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) out.add(arr.optString(i));
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Edita nome/servidor/usuario/senha de uma lista salva.
     *  Senha vazia mantem a atual. */
    public static boolean updateSource(Context context, String sourceId,
                                       String label, String url,
                                       String username, String password) {
        try {
            JSONObject root = catalogJson(context);
            JSONArray sources = root.optJSONArray("sources");
            if (sources == null) return false;
            for (int i = 0; i < sources.length(); i++) {
                JSONObject source = sources.optJSONObject(i);
                if (source != null && sourceId.equals(source.optString("id"))) {
                    source.put("label", label != null ? label.trim() : "");
                    if (url != null && !url.trim().isEmpty()) {
                        source.put("url", url.trim());
                    }
                    if (username != null) source.put("username", username.trim());
                    if (password != null && !password.isEmpty()) {
                        source.put("password", password);
                    }
                    write(context, "catalog.json", root.toString());
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static void removeSource(Context context, String sourceId) {
        try {
            JSONObject root = catalogJson(context);
            JSONArray items = root.optJSONArray("items");
            JSONArray keptItems = new JSONArray();
            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject item = items.optJSONObject(i);
                    if (item != null && !sourceId.equals(item.optString("sourceId"))) {
                        keptItems.put(item);
                    }
                }
            }
            JSONArray sources = root.optJSONArray("sources");
            JSONArray keptSources = new JSONArray();
            if (sources != null) {
                for (int i = 0; i < sources.length(); i++) {
                    JSONObject source = sources.optJSONObject(i);
                    if (source != null && !sourceId.equals(source.optString("id"))) {
                        keptSources.put(source);
                    }
                }
            }
            root.put("items", keptItems);
            root.put("sources", keptSources);
            write(context, "catalog.json", root.toString());
        } catch (Exception ignored) {}
    }

    public static void clearHistory(Context context) {
        try {
            write(context, "history.json", "[]");
            JSONObject root = catalogJson(context);
            root.put("history", new JSONArray());
            write(context, "catalog.json", root.toString());
        } catch (Exception ignored) {}
    }

    public static void clearFavorites(Context context) {
        try { write(context, "favorites.json", "[]"); } catch (Exception ignored) {}
    }

    public static void clearAllData(Context context) {
        clearCache(context);
        clearHistory(context);
        clearFavorites(context);
        try { write(context, "catalog.json", "{}"); } catch (Exception ignored) {}
    }

    // Perfis locais: favoritos/historico separados por perfil.
    private static String profileKey(String profile) {
        return profile.toLowerCase(java.util.Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-");
    }

    public static java.util.List<String> profiles(Context context) {
        java.util.List<String> out = new ArrayList<>();
        String raw = context.getSharedPreferences("bee-native", Context.MODE_PRIVATE)
            .getString("profiles", "Principal");
        for (String name : raw.split("\n")) {
            if (!name.trim().isEmpty() && !out.contains(name.trim())) out.add(name.trim());
        }
        if (out.isEmpty()) out.add("Principal");
        return out;
    }

    public static String currentProfile(Context context) {
        return context.getSharedPreferences("bee-native", Context.MODE_PRIVATE)
            .getString("currentProfile", "Principal");
    }

    /** Avatares dos perfis: emoji + cor do disco. */
    public static final String[][] AVATARS = {
        {"🐝", "#FFC400"}, {"🦋", "#A855F7"}, {"🐞", "#EF4444"},
        {"🦗", "#22C55E"}, {"🐛", "#84CC16"}, {"🐜", "#F97316"},
        {"🕷️", "#6B7280"}, {"🦂", "#B45309"}, {"🪲", "#0EA5E9"},
        {"🐌", "#EC4899"},
    };

    public static boolean addProfile(Context context, String name) {
        java.util.List<String> list = profiles(context);
        if (list.contains(name)) return true;
        if (list.size() >= 4) return false;
        list.add(name);
        context.getSharedPreferences("bee-native", Context.MODE_PRIVATE).edit()
            .putString("profiles", String.join("\n", list)).apply();
        return true;
    }

    public static int profileAvatarIndex(Context context, String name) {
        String saved = context.getSharedPreferences("bee-native", Context.MODE_PRIVATE)
            .getString("profileAvatars", "");
        for (String line : saved.split("\n")) {
            String[] parts = line.split("\t");
            if (parts.length == 2 && parts[0].equals(name)) {
                try {
                    int idx = Integer.parseInt(parts[1]);
                    if (idx >= 0 && idx < AVATARS.length) return idx;
                } catch (Exception ignored) {}
            }
        }
        int pos = profiles(context).indexOf(name);
        return Math.max(0, pos) % AVATARS.length;
    }

    public static String[] profileAvatar(Context context, String name) {
        return AVATARS[profileAvatarIndex(context, name)];
    }

    public static void setProfileAvatar(Context context, String name, int index) {
        android.content.SharedPreferences prefs =
            context.getSharedPreferences("bee-native", Context.MODE_PRIVATE);
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (String line : prefs.getString("profileAvatars", "").split("\n")) {
            if (!line.isEmpty() && !line.startsWith(name + "\t")) lines.add(line);
        }
        lines.add(name + "\t" + index);
        prefs.edit().putString("profileAvatars", String.join("\n", lines)).apply();
    }

    /** Tipo de conta: "adulto" (padrao) ou "crianca". */
    public static String profileType(Context context, String name) {
        String saved = context.getSharedPreferences("bee-native",
            Context.MODE_PRIVATE).getString("profileTypes", "");
        for (String line : saved.split("\n")) {
            String[] parts = line.split("\t");
            if (parts.length == 2 && parts[0].equals(name)) return parts[1];
        }
        return "adulto";
    }

    public static void setProfileType(Context context, String name,
                                      String type) {
        android.content.SharedPreferences prefs =
            context.getSharedPreferences("bee-native", Context.MODE_PRIVATE);
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (String line : prefs.getString("profileTypes", "").split("\n")) {
            if (!line.isEmpty() && !line.startsWith(name + "\t")) {
                lines.add(line);
            }
        }
        lines.add(name + "\t" + type);
        prefs.edit().putString("profileTypes",
            String.join("\n", lines)).apply();
    }

    public static void deleteProfile(Context context, String name) {
        java.util.List<String> list = profiles(context);
        if (list.size() <= 1 || !list.contains(name)) return;
        if (name.equals(currentProfile(context))) {
            for (String other : list) {
                if (!other.equals(name)) {
                    switchProfile(context, other);
                    break;
                }
            }
        }
        list.remove(name);
        context.getSharedPreferences("bee-native", Context.MODE_PRIVATE).edit()
            .putString("profiles", String.join("\n", list)).apply();
    }

    public static void switchProfile(Context context, String next) {
        String current = currentProfile(context);
        if (current.equals(next)) return;
        try {
            String fav = read(context, "favorites.json");
            String hist = read(context, "history.json");
            write(context, "favorites-" + profileKey(current) + ".json",
                fav != null ? fav : "[]");
            write(context, "history-" + profileKey(current) + ".json",
                hist != null ? hist : "[]");
            String nextFav = read(context, "favorites-" + profileKey(next) + ".json");
            String nextHist = read(context, "history-" + profileKey(next) + ".json");
            write(context, "favorites.json", nextFav != null ? nextFav : "[]");
            write(context, "history.json", nextHist != null ? nextHist : "[]");
            // NAO reescreve catalog.json: invalidava o cache e forcava
            // reparse de 43 mil itens a cada troca de perfil (travamento).
            // history.json do perfil e a fonte autoritativa do historico.
        } catch (Exception ignored) {}
        context.getSharedPreferences("bee-native", Context.MODE_PRIVATE).edit()
            .putString("currentProfile", next).apply();
    }

    // ---------- episódios assistidos (por perfil) ----------
    // Chave: seriesId#s{temporada}e{numero} -> {pos, dur, ts}
    private static String watchedFile(Context context) {
        return "watched-" + profileKey(currentProfile(context)) + ".json";
    }
    public static JSONObject watchedEpisodes(Context context) {
        try {
            String raw = read(context, watchedFile(context));
            if (raw != null && !raw.trim().isEmpty()) return new JSONObject(raw);
        } catch (Exception ignored) {}
        return new JSONObject();
    }
    public static void markEpisode(Context context, String epKey,
                                   double posSec, double durSec) {
        try {
            JSONObject all = watchedEpisodes(context);
            JSONObject o = all.optJSONObject(epKey);
            if (o == null) o = new JSONObject();
            double oldPos = o.optDouble("pos", 0);
            // nunca regride: rebobinar pra rever não desmarca
            o.put("pos", Math.max(oldPos, posSec));
            if (durSec > 0) o.put("dur", durSec);
            o.put("ts", System.currentTimeMillis());
            all.put(epKey, o);
            write(context, watchedFile(context), all.toString());
        } catch (Exception ignored) {}
    }
    public static void setEpisodeWatched(Context context, String epKey, boolean watched) {
        try {
            JSONObject all = watchedEpisodes(context);
            if (watched) {
                JSONObject o = all.optJSONObject(epKey);
                if (o == null) o = new JSONObject();
                double dur = o.optDouble("dur", 0);
                o.put("pos", dur > 0 ? dur : 999999);
                o.put("manual", true);
                o.put("ts", System.currentTimeMillis());
                all.put(epKey, o);
            } else {
                all.remove(epKey);
            }
            write(context, watchedFile(context), all.toString());
        } catch (Exception ignored) {}
    }
    /** true se assistiu >= 85% (ou marcou manualmente). */
    public static boolean isEpisodeWatched(JSONObject watched, String epKey) {
        JSONObject o = watched.optJSONObject(epKey);
        if (o == null) return false;
        if (o.optBoolean("manual", false)) return true;
        double pos = o.optDouble("pos", 0), dur = o.optDouble("dur", 0);
        return dur > 0 ? pos >= dur * 0.85 : pos > 600;
    }

    public static void clearCache(Context context) {
        new File(context.getFilesDir(), "catalog.json").delete();
        new File(context.getFilesDir(), "epg.json").delete();
    }
}
