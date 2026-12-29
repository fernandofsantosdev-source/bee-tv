package br.com.nexustv.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IVLCVout;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Catalogo nativo (canais/filmes/series): listas recicladas do Android,
 * foco de controle nativo e capas com cache. E a tela que substitui a
 * grade da WebView, onde a box fraca sofria. Le catalog.json/epg.json/
 * favorites.json exportados pela interface e devolve favoritos e
 * posicoes assistidas ao fechar.
 */
public class BeeCatalogActivity extends Activity {
    public interface ResultCallback { void onResult(String resultJson); }
    public static ResultCallback callback;

    static int BG = Color.parseColor("#050505");
    int PANEL = Color.parseColor("#0D0D0D");
    int PANEL2 = Color.parseColor("#1B1B1B");
    int accent = Color.parseColor("#FFC400");
    private String appliedTheme;
    int accent2 = Color.parseColor("#FFD23F");
    static final int BLUE = Color.parseColor("#22B8FF");
    static int TEXT = Color.WHITE;
    static int MUTED = 0xFFA8A8A8;
    int LINE = Color.parseColor("#2A2A2A");

    static class Item {
        String id, kind, name, url, logo, category, tvgId, year, rating, description, sourceId, seriesId;
        java.util.List<String[]> copies; // {rotulo, url} FHD/HD/SD/reserva
    }
    static class Source {
        String id, type, url, username, password;
    }
    static class Episode {
        String title, url, plot, duration;
        int season, num;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(8);
    private static final java.util.Set<String> imageInFlight =
        java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private static final LruCache<String, Bitmap> imageCache = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };

    private String tab = "movies";
    private String kind = "movie";
    private List<Item> all = new ArrayList<>();
    private Map<String, Source> sources = new HashMap<>();
    private Map<String, List<String[]>> epg = new HashMap<>();

    // Catalogo interpretado fica em memoria entre entradas: abrir
    // Filmes/SERIES/Canais nao relê 34 mil itens do disco toda vez.
    // Se o arquivo mudar (atualizar conteudo), o carimbo muda e relê.
    private static List<Item> cachedAll = null;
    private static Map<String, Source> cachedSourcesMap = null;
    private static Map<String, Double> cachedCatalogHistory = null;
    private static Map<String, List<String[]>> cachedEpg = null;
    private static long cachedCatalogStamp = -1L;
    private static long cachedEpgStamp = -1L;

    private long fileStamp(String name) {
        File f = new File(getFilesDir(), name);
        return f.exists() ? f.lastModified() ^ (f.length() << 1) : 0L;
    }
    private final Set<String> favorites = new HashSet<>();
    private JSONObject watchedCache = null;
    private JSONObject watched() {
        if (watchedCache == null) watchedCache = BeeNativeStore.watchedEpisodes(this);
        return watchedCache;
    }
    private static String epKey(String seriesId, Episode ep) {
        return seriesId + "#s" + ep.season + "e" + ep.num;
    }
    /** Grava favoritos na hora: no fluxo nativo ninguém mais grava. */
    private void persistFavorites() {
        io.execute(() -> {
            try {
                JSONArray arr = new JSONArray();
                synchronized (favorites) { for (String f : favorites) arr.put(f); }
                BeeNativeStore.write(this, "favorites.json", arr.toString());
            } catch (Exception ignored) {}
        });
    }
    /** Grava/atualiza a entrada de histórico deste item. */
    private void persistHistoryEntry(String itemId, double pos, double dur) {
        io.execute(() -> {
            try {
                String raw = readFile("history.json");
                JSONArray old = raw != null ? new JSONArray(raw) : new JSONArray();
                JSONArray out = new JSONArray();
                JSONObject entry = new JSONObject();
                entry.put("itemId", itemId);
                entry.put("position", pos);
                entry.put("duration", dur);
                entry.put("ts", System.currentTimeMillis());
                out.put(entry);
                for (int i = 0; i < old.length() && out.length() < 300; i++) {
                    JSONObject o = old.optJSONObject(i);
                    if (o != null && !itemId.equals(o.optString("itemId"))) out.put(o);
                }
                BeeNativeStore.write(this, "history.json", out.toString());
            } catch (Exception ignored) {}
        });
    }
    private static String fmtClock(double sec) {
        int t = (int) Math.max(0, sec);
        return t >= 3600
            ? String.format(Locale.US, "%d:%02d:%02d", t/3600, (t%3600)/60, t%60)
            : String.format(Locale.US, "%d:%02d", t/60, t%60);
    }
    private final Map<String, Double> historyPos = new HashMap<>();
    private final JSONArray plays = new JSONArray();
    private static String[] pendingQueueKeys = null;

    private List<Item> kindItems = new ArrayList<>();
    private List<String> categories = new ArrayList<>();
    private final Map<String, Integer> categoryCounts = new HashMap<>();
    private String currentCategory = "Todas";
    private String query = "";
    private EditText searchBox;
    private boolean clearingSearch = false;

    private RecyclerView categoryList;
    private RecyclerView grid;
    private TextView headerCount;
    private TextView subTitle;
    private boolean sortAZ = false;
    private ProgressBar loading;
    private CategoryAdapter categoryAdapter;
    private GridAdapter gridAdapter;
    private FrameLayout detailOverlay;
    private Item detailItem;
    private boolean returnedFromPlayer = false;
    private boolean finished = false;
    private Runnable pendingFilter;
    private ExoPlayer previewPlayer;
    private PlayerView previewView;
    private SurfaceView previewSurface;
    private LibVLC previewLibVlc;
    private MediaPlayer previewVlc;
    private boolean previewVlcPlaying = false;
    private long previewLastTime = -1;
    private long previewStallSince = 0;
    private Runnable previewStallCheck;
    private static int channelRowSeq = 0;
    private ProgressBar previewLoading;
    private View previewCover;
    private TextView previewName;
    private TextView previewMeta;
    private LinearLayout epgBox;
    private Item previewItem;
    private int previewAttempt = 0;
    private Runnable pendingPreview;
    private Runnable previewWatchdog;
    private int previewGeneration = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        tab = getIntent().getStringExtra("tab") != null ? getIntent().getStringExtra("tab") : "movies";
        accent = BeeTheme.accent(this);
        appliedTheme = BeeTheme.id(this);
        accent2 = BeeTheme.accent2(this);
        PANEL = BeeTheme.surface(this);
        PANEL2 = BeeTheme.surface2(this);
        TEXT = BeeTheme.text(this);
        MUTED = BeeTheme.muted(this);
        LINE = BeeTheme.border(this);
        BG = BeeTheme.bgMid(this);
        kind = "live".equals(tab) ? "live"
            : "series".equals(tab) ? "series"
            : "favorites".equals(tab) || "history".equals(tab) || "search".equals(tab)
                ? tab : "movie";
        String initialQuery = getIntent().getStringExtra("query");
        if (initialQuery != null) query = initialQuery.trim().toLowerCase(Locale.ROOT);
        String title = getIntent().getStringExtra("title");
        if (title == null || title.isEmpty()) {
            title = "live".equals(kind) ? "TV AO VIVO"
                : "series".equals(kind) ? "SÉRIES"
                : "favorites".equals(kind) ? "FAVORITOS"
                : "history".equals(kind) ? "HISTÓRICO"
                : "search".equals(kind) ? "BUSCAR" : "FILMES";
        }
        setContentView(buildLayout(title));
        loadData();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Voltou do player com o detalhe aberto: reabre atualizado
        // (check de assistido, botao Continuar) em vez de cair na grade.
        if (returnedFromPlayer) {
            returnedFromPlayer = false;
            if (detailOverlay != null
                    && detailOverlay.getVisibility() == View.VISIBLE
                    && detailItem != null) {
                watchedCache = null;
                openDetail(detailItem);
            }
        }
        if ("live".equals(kind) && previewItem != null
                && previewPlayer == null && !finished) {
            schedulePreview(previewItem);
        }
        if (appliedTheme != null && !appliedTheme.equals(BeeTheme.id(this))) {
            recreate();
            overridePendingTransition(0, 0);
        }
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable rounded(int color, float radius, int strokeColor, int strokeWidth) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (strokeWidth > 0) d.setStroke(dp(strokeWidth), strokeColor);
        return d;
    }

    private GradientDrawable yellowGradient(float radius) {
        int base = BeeTheme.isLight(this) ? 0xFFFFC400 : accent;
        GradientDrawable d = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, new int[]{BeeTheme.blend(base, 0.10), BeeTheme.blend(base, 0.46)});
        d.setCornerRadius(dp(radius));
        return d;
    }

    private void clipRounded(View view, float radius) {
        view.setClipToOutline(true);
        view.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(radius));
            }
        });
    }

    private String fmt(int n) {
        return String.format(Locale.US, "%,d", n).replace(',', '.');
    }

    private View buildLayout(String title) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(new BeeBackdrop(this));

        // ---- Topo igual a interface da casa: voltar redondo, abelha, busca em pilula ----
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(14), dp(20), dp(12));


        ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        clipRounded(logo, 99);
        try (InputStream in = getAssets().open("public/logo.png")) {
            logo.setImageBitmap(BitmapFactory.decodeStream(in));
        } catch (Exception ignored) {}
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(dp(80), dp(80));
        logoParams.setMargins(0, 0, 0, 0);
        header.addView(logo, logoParams);

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setPadding(dp(10), 0, 0, 0);
        TextView brandTop = new TextView(this);
        brandTop.setText("BUMBLEE");
        brandTop.setTextColor(accent2);
        brandTop.setTextSize(11);
        brandTop.setTypeface(Typeface.DEFAULT_BOLD);
        brandTop.setLetterSpacing(0.35f);
        brand.addView(brandTop);
        TextView brandBottom = new TextView(this);
        android.text.SpannableString brandText = new android.text.SpannableString("BEE TV");
        brandText.setSpan(new android.text.style.ForegroundColorSpan(accent),
            4, 6, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        brandBottom.setText(brandText);
        brandBottom.setTextColor(TEXT);
        brandBottom.setTextSize(19);
        brandBottom.setTypeface(Typeface.DEFAULT_BOLD);
        brand.addView(brandBottom);
        header.addView(brand);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(accent);
        titleView.setTextSize(13);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setLetterSpacing(0.18f);
        titleView.setPadding(dp(22), 0, 0, 0);
        header.addView(titleView, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        EditText search = new EditText(this);
        searchBox = search;
        search.setId(9201);
        search.setNextFocusDownId(9203);
        search.setNextFocusLeftId(9202);
        search.setNextFocusUpId(9201);
        search.setHint("Pesquisar…");
        search.setHintTextColor(MUTED);
        search.setTextColor(TEXT);
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setBackground(rounded(PANEL2, 99, LINE, 1));
        search.setPadding(dp(22), dp(12), dp(22), dp(12));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (clearingSearch) return;
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                if (!query.isEmpty() && !"Todas".equals(currentCategory)) {
                    currentCategory = "Todas";
                    if (categoryAdapter != null) {
                        categoryAdapter.notifyDataSetChanged();
                    }
                }
                scheduleFilter(300);
            }
        });
        header.addView(search, new LinearLayout.LayoutParams(
            dp(330), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(header);

        View divider = new View(this);
        divider.setBackgroundColor(BeeTheme.border(this));
        root.addView(divider, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);

        categoryList = new RecyclerView(this);
        categoryList.setId(9204);
        categoryList.setLayoutManager(new LinearLayoutManager(this));
        GradientDrawable sidebarBg = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{BeeTheme.surface(this), BeeTheme.bgBottom(this)});
        categoryList.setBackground(sidebarBg);
        categoryList.setPadding(dp(10), dp(10), dp(10), dp(10));
        categoryAdapter = new CategoryAdapter();
        categoryList.setAdapter(categoryAdapter);
        body.addView(categoryList, new LinearLayout.LayoutParams(
            dp("live".equals(kind) ? 238 : 252), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);

        LinearLayout subHeader = new LinearLayout(this);
        subHeader.setOrientation(LinearLayout.VERTICAL);
        subHeader.setPadding(dp(20), dp(12), dp(18), dp(6));
        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setGravity(Gravity.CENTER_VERTICAL);
        subTitle = new TextView(this);
        subTitle.setText("Todas");
        subTitle.setTextColor(TEXT);
        subTitle.setTextSize(22);
        subTitle.setTypeface(Typeface.DEFAULT_BOLD);
        subTitle.setMaxLines(1);
        subTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        subRow.addView(subTitle, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerCount = new TextView(this);
        headerCount.setTextColor(MUTED);
        headerCount.setTextSize(13);
        headerCount.setMaxLines(1);
        headerCount.setEllipsize(android.text.TextUtils.TruncateAt.END);
        headerCount.setPadding(0, dp(2), 0, 0);
        Button sort = new Button(this);
        sort.setId(9202);
        sort.setNextFocusDownId(9203);
        sort.setNextFocusRightId(9201);
        sort.setNextFocusLeftId(9204);
        sort.setText("A–Z");
        sort.setTextSize(14);
        sort.setTypeface(Typeface.DEFAULT_BOLD);
        sort.setAllCaps(false);
        sort.setTextColor(TEXT);
        sort.setFocusable(true);
        sort.setBackground(rounded(PANEL2, 99, LINE, 1));
        sort.setPadding(dp(20), dp(9), dp(20), dp(9));
        sort.setOnClickListener(v -> {
            sortAZ = !sortAZ;
            sort.setBackground(sortAZ ? yellowGradient(99) : rounded(PANEL2, 99, LINE, 1));
            sort.setTextColor(sortAZ ? Color.BLACK : TEXT);
            applyFilter();
        });
        subRow.addView(sort);
        subHeader.addView(subRow);
        subHeader.addView(headerCount);
        right.addView(subHeader);

        FrameLayout gridWrap = new FrameLayout(this);
        grid = new RecyclerView(this);
        grid.setId(9203);
        grid.setFocusable(true);
        grid.setDescendantFocusability(
            android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
        grid.setItemViewCacheSize(10);
        int columns = "live".equals(kind) ? 1 : 5;
        grid.setLayoutManager(new GridLayoutManager(this, columns));
        grid.setPadding(dp(14), dp(8), dp(14), dp(14));
        gridAdapter = new GridAdapter();
        grid.setAdapter(gridAdapter);
        gridWrap.addView(grid, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loading = new ProgressBar(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER);
        gridWrap.addView(loading, lp);
        right.addView(gridWrap, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        body.addView(right, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, "live".equals(kind) ? 1.02f : 1f));
        if ("live".equals(kind)) body.addView(buildPreviewPanel(),
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.08f));

        root.addView(body, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        frame.addView(root, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        detailOverlay = new FrameLayout(this);
        detailOverlay.setVisibility(View.GONE);
        detailOverlay.setBackgroundColor(Color.parseColor("#D9000000"));
        frame.addView(detailOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return frame;
    }

    // ---------- Previa do canal ao vivo (padrao da referencia) ----------
    private View buildPreviewPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(6), dp(14), dp(18), dp(14));

        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(rounded(Color.BLACK, 12, LINE, 1));
        clipRounded(frame, 12);
        previewView = new PlayerView(this);
        previewView.setUseController(false);
        previewView.setFocusable(false);
        previewView.setFocusableInTouchMode(false);
        frame.addView(previewView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        previewSurface = new SurfaceView(this);
        previewSurface.setFocusable(false);
        previewSurface.setVisibility(View.GONE);
        frame.addView(previewSurface, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        previewCover = new View(this);
        previewCover.setBackgroundColor(Color.BLACK);
        previewCover.setVisibility(View.GONE);
        frame.addView(previewCover, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView liveBadge = new TextView(this);
        liveBadge.setText("● AO VIVO");
        liveBadge.setTextColor(Color.BLACK);
        liveBadge.setTextSize(11);
        liveBadge.setTypeface(Typeface.DEFAULT_BOLD);
        liveBadge.setBackground(yellowGradient(5));
        liveBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.START);
        badgeLp.setMargins(dp(10), dp(10), 0, 0);
        frame.addView(liveBadge, badgeLp);
        previewLoading = new ProgressBar(this);
        previewLoading.setVisibility(View.GONE);
        frame.addView(previewLoading, new FrameLayout.LayoutParams(
            dp(44), dp(44), Gravity.CENTER));
        panel.addView(frame, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.15f));

        previewName = detailText("", TEXT, 21, true);
        previewName.setPadding(0, dp(14), 0, 0);
        previewName.setMaxLines(1);
        previewName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        panel.addView(previewName);
        previewMeta = detailText("", MUTED, 13, false);
        previewMeta.setPadding(0, dp(3), 0, dp(10));
        panel.addView(previewMeta);

        epgBox = new LinearLayout(this);
        epgBox.setOrientation(LinearLayout.VERTICAL);
        panel.addView(epgBox, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView hint = detailText(
            "OK assistir em tela cheia  •  Segurar OK favoritar",
            MUTED, 12, false);
        panel.addView(hint);
        return panel;
    }

    private void schedulePreview(Item item) {
        if (previewItem == item && previewVlcPlaying) return;
        if (pendingPreview != null) handler.removeCallbacks(pendingPreview);
        pendingPreview = () -> previewChannel(item, 0);
        handler.postDelayed(pendingPreview, 450);
    }

    /** Copia que a pessoa escolheu no player pra este canal. */
    private String chosenUrl(Item item) {
        if (item.copies == null) return item.url;
        String saved = getSharedPreferences("bee-native", MODE_PRIVATE)
            .getString("quality-" + item.id, null);
        if (saved != null) {
            for (String[] c : item.copies) if (saved.equals(c[1])) return saved;
        }
        return item.url;
    }

    private void putCopies(android.content.Intent intent, Item item) {
        if (item.copies == null) return;
        String[] labels = new String[item.copies.size()];
        String[] urls = new String[item.copies.size()];
        for (int i = 0; i < item.copies.size(); i++) {
            labels[i] = item.copies.get(i)[0];
            urls[i] = item.copies.get(i)[1];
        }
        intent.putExtra("copiesLabels", labels);
        intent.putExtra("copiesUrls", urls);
        intent.putExtra("channelKey", item.id);
    }

    private boolean exoFailedFor(Item item) {
        return getSharedPreferences("bee-native", MODE_PRIVATE)
            .getBoolean("exoFailed3-" + item.sourceId, false);
    }

    private void previewChannel(Item item, int attempt) {
        if (!"live".equals(kind) || finished) return;
        if (attempt == 0 && exoFailedFor(item)) {
            previewItem = item;
            if (previewName != null) previewName.setText(item.name);
            buildEpgRows(item);
            previewWithVlc(item);
            return;
        }
        stopVlcPreview();
        if (previewSurface != null) previewSurface.setVisibility(View.GONE);
        if (previewView != null) previewView.setVisibility(View.VISIBLE);
        previewItem = item;
        previewAttempt = attempt;
        if (previewName != null) previewName.setText(item.name);
        String q = qualityOf(item.name);
        if (previewMeta != null) {
            previewMeta.setText(prettyCategory(item.category)
                + (q != null ? "   •   " + q : "")
                + (favorites.contains(item.id) ? "   •   ★ Favorito" : ""));
        }
        buildEpgRows(item);
        List<String> variants = variantsOf(item, chosenUrl(item));
        String chosen = variants.get(Math.min(attempt, variants.size() - 1));
        if (previewPlayer == null) {
            DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("VLC/3.0.20 LibVLC/3.0.20")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(12000)
                .setReadTimeoutMs(20000);
            previewPlayer = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(http))
                .setLoadControl(new DefaultLoadControl.Builder()
                    .setBufferDurationsMs(3000, 12000, 1000, 2000)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build())
                .build();
            previewPlayer.setVolume(0.6f);
            previewView.setPlayer(previewPlayer);
            previewPlayer.addListener(new Player.Listener() {
                @Override public void onPlaybackStateChanged(int state) {
                    if (previewLoading != null) {
                        previewLoading.setVisibility(
                            state == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
                    }
                }
                @Override public void onPlayerError(PlaybackException error) {
                    if (previewItem == null || finished) return;
                    getSharedPreferences("bee-native", MODE_PRIVATE).edit()
                        .putBoolean("exoFailed3-" + previewItem.sourceId, true)
                        .apply();
                    previewWithVlc(previewItem);
                }
            });
        }
        if (previewLoading != null) previewLoading.setVisibility(View.VISIBLE);
        try {
            previewPlayer.stop();
            previewPlayer.clearMediaItems();
        } catch (Exception ignored) {}
        previewPlayer.setMediaItem(MediaItem.fromUri(android.net.Uri.parse(chosen)));
        previewPlayer.prepare();
        previewPlayer.setPlayWhenReady(true);
        final int generation = ++previewGeneration;
        final Item watched = item;
        final int watchedAttempt = attempt;
        if (previewWatchdog != null) handler.removeCallbacks(previewWatchdog);
        previewWatchdog = () -> {
            if (finished || generation != previewGeneration
                    || previewPlayer == null
                    || previewPlayer.getPlaybackState() == Player.STATE_READY) {
                return;
            }
            try { previewPlayer.stop(); } catch (Exception ignored) {}
            getSharedPreferences("bee-native", MODE_PRIVATE).edit()
                .putBoolean("exoFailed3-" + watched.sourceId, true).apply();
            previewWithVlc(watched);
        };
        handler.postDelayed(previewWatchdog,
            8000);
        // Vigia: previa congelada (sem avancar posicao) reconecta sozinha.
        if (previewStallCheck != null) handler.removeCallbacks(previewStallCheck);
        previewLastTime = -1;
        previewStallSince = 0;
        previewStallCheck = new Runnable() {
            @Override public void run() {
                if (finished || generation != previewGeneration
                        || previewPlayer == null) return;
                int state = previewPlayer.getPlaybackState();
                long pos = previewPlayer.getCurrentPosition();
                if (state == Player.STATE_READY
                        || state == Player.STATE_BUFFERING) {
                    if (pos != previewLastTime) {
                        previewLastTime = pos;
                        previewStallSince = 0;
                    } else if (previewStallSince == 0) {
                        previewStallSince = System.currentTimeMillis();
                    } else if (System.currentTimeMillis()
                            - previewStallSince > 6000) {
                        previewStallSince = 0;
                        previewLastTime = -1;
                        try {
                            previewPlayer.seekToDefaultPosition();
                            previewPlayer.prepare();
                            previewPlayer.setPlayWhenReady(true);
                        } catch (Exception ignored) {
                            previewWithVlc(watched);
                            return;
                        }
                    }
                }
                handler.postDelayed(this, 2000);
            }
        };
        handler.postDelayed(previewStallCheck, 4000);
    }

    private void buildEpgRows(Item item) {
        if (epgBox == null) return;
        epgBox.removeAllViews();
        List<String[]> programs = item.tvgId != null ? epg.get(item.tvgId) : null;
        long now = System.currentTimeMillis();
        List<String[]> upcoming = new ArrayList<>();
        if (programs != null) {
            for (String[] prog : programs) {
                try {
                    if (safeLong(prog[2]) > now) upcoming.add(prog);
                } catch (Exception ignored) {}
            }
            upcoming.sort((a, b) -> Long.compare(
                safeLong(a[1]), safeLong(b[1])));
        }
        if (upcoming.isEmpty()) {
            TextView empty = detailText("Guia não disponível para este canal.",
                MUTED, 14, false);
            empty.setPadding(0, dp(6), 0, 0);
            epgBox.addView(empty);
            return;
        }
        java.text.SimpleDateFormat fmtTime =
            new java.text.SimpleDateFormat("HH:mm", Locale.ROOT);
        upcoming = dedupePrograms(upcoming, now);
        int shown = 0;
        for (String[] prog : upcoming) {
            if (shown >= 3) break;
            long start = safeLong(prog[1]);
            long stop = safeLong(prog[2]);
            boolean isNow = start <= now && now < stop;
            LinearLayout rowBox = new LinearLayout(this);
            rowBox.setOrientation(LinearLayout.VERTICAL);
            rowBox.setPadding(dp(14), dp(10), dp(14), dp(10));
            rowBox.setBackground(rounded(
                isNow ? BeeTheme.surface2(this) : PANEL,
                10, isNow ? accent : LINE, 1));
            TextView line = detailText(
                (isNow ? "AGORA   " : "A SEGUIR   ")
                    + fmtTime.format(new java.util.Date(start)) + " – "
                    + fmtTime.format(new java.util.Date(stop)) + "   " + prog[0],
                isNow ? accent2 : TEXT, 14, isNow);
            line.setMaxLines(1);
            line.setEllipsize(android.text.TextUtils.TruncateAt.END);
            rowBox.addView(line);
            if (isNow && stop > start) {
                ProgressBar bar = new ProgressBar(this, null,
                    android.R.attr.progressBarStyleHorizontal);
                bar.setMax(100);
                bar.setProgress((int) Math.min(100,
                    Math.max(0, (now - start) * 100 / (stop - start))));
                bar.setProgressTintList(
                    android.content.res.ColorStateList.valueOf(accent));
                bar.setProgressBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(
                        Color.parseColor("#333333")));
                LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(5));
                barLp.topMargin = dp(8);
                rowBox.addView(bar, barLp);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(8);
            epgBox.addView(rowBox, rowLp);
            shown++;
        }
    }

    /** Reserva da prévia: motor VLC, que abre canal que o nativo recusa. */
    private void previewWithVlc(Item item) {
        previewWithVlc(item, item.url, false);
    }

    private void previewWithVlc(Item item, String url, boolean isAlt) {
        if (finished || item == null || previewSurface == null) return;
        if (previewVlc != null) {
            try {
                IVLCVout oldVout = previewVlc.getVLCVout();
                if (oldVout.areViewsAttached()) oldVout.detachViews();
            } catch (Throwable ignored) {}
            try { previewVlc.stop(); } catch (Throwable ignored) {}
            try { previewVlc.release(); } catch (Throwable ignored) {}
            previewVlc = null;
        }
        if (previewView != null) previewView.setVisibility(View.GONE);
        // Capa preta esconde o frame do canal anterior ate o novo tocar.
        // (Surface INVISIBLE nunca e criada e a previa nao abre.)
        previewSurface.setVisibility(View.VISIBLE);
        if (previewCover != null) previewCover.setVisibility(View.VISIBLE);
        if (previewLoading != null) previewLoading.setVisibility(View.VISIBLE);
        previewVlcPlaying = false;
        previewLastTime = -1;
        previewStallSince = 0;
        final int generation = ++previewGeneration;
        if (previewStallCheck != null) handler.removeCallbacks(previewStallCheck);
        previewStallCheck = new Runnable() {
            @Override public void run() {
                if (finished || generation != previewGeneration) return;
                if (previewVlcPlaying && previewVlc != null) {
                    if (previewStallSince == 0) {
                        previewStallSince = System.currentTimeMillis();
                    } else if (System.currentTimeMillis() - previewStallSince > 7000) {
                        // Frame congelado: reconecta a previa sozinho.
                        previewStallSince = 0;
                        previewLastTime = -1;
                        previewWithVlc(item);
                        return;
                    }
                }
                handler.postDelayed(this, 2000);
            }
        };
        handler.postDelayed(previewStallCheck, 4000);
        try {
            if (previewLibVlc == null) {
                ArrayList<String> options = new ArrayList<>();
                options.add("--http-reconnect");
                options.add("--network-caching=2500");
                options.add("--live-caching=2500");
                options.add("--drop-late-frames");
                options.add("--skip-frames");
                options.add("--deinterlace=-1");
                options.add("--deinterlace-mode=linear");
                previewLibVlc = new LibVLC(this, options);
            }
            previewVlc = new MediaPlayer(previewLibVlc);
            previewVlc.setEventListener(event -> {
                if (generation != previewGeneration) return;
                if (event.type == MediaPlayer.Event.TimeChanged) {
                    long t = event.getTimeChanged();
                    if (t != previewLastTime) {
                        previewLastTime = t;
                        previewStallSince = 0;
                    }
                }
                if (event.type == MediaPlayer.Event.Playing) {
                    previewVlcPlaying = true;
                    handler.post(() -> {
                        if (previewCover != null) {
                            previewCover.setVisibility(View.GONE);
                        }
                        if (previewLoading != null) {
                            previewLoading.setVisibility(View.GONE);
                        }
                        if (previewMeta != null) {
                            String q = qualityOf(item.name);
                            previewMeta.setText(prettyCategory(item.category)
                                + (q != null ? "   •   " + q : ""));
                        }
                    });
                } else if (event.type == MediaPlayer.Event.EncounteredError) {
                    handler.post(() -> {
                        List<String> vars = variantsOf(item, item.url);
                        if (!isAlt && vars.size() > 1 && !vars.get(1).equals(url)) {
                            previewWithVlc(item, vars.get(1), true);
                        } else {
                            failPreview();
                        }
                    });
                }
            });
            IVLCVout vout = previewVlc.getVLCVout();
            if (!vout.areViewsAttached()) {
                vout.setVideoView(previewSurface);
                vout.attachViews();
            }
            previewSurface.post(() -> {
                try {
                    vout.setWindowSize(
                        Math.max(320, previewSurface.getWidth()),
                        Math.max(180, previewSurface.getHeight()));
                } catch (Throwable ignored) {}
            });
            Media media = new Media(previewLibVlc, android.net.Uri.parse(url));
            media.setHWDecoderEnabled(true, false);
            media.addOption(":network-caching=2500");
            media.addOption(":live-caching=2500");
            media.addOption(":http-reconnect");
            media.addOption(":aspect-ratio=16:9");
            media.addOption(":video-filter=adjust:sharpen");
            media.addOption(":brightness=1.02");
            media.addOption(":contrast=1.10");
            media.addOption(":saturation=1.08");
            media.addOption(":sharpen-sigma=0.075");
            previewVlc.setMedia(media);
            media.release();
            previewVlc.setVolume(60);
            previewVlc.play();
        } catch (Throwable t) {
            failPreview();
            return;
        }
        if (previewWatchdog != null) handler.removeCallbacks(previewWatchdog);
        previewWatchdog = () -> {
            if (generation == previewGeneration && !previewVlcPlaying) {
                List<String> vars = variantsOf(item, item.url);
                if (!isAlt && vars.size() > 1 && !vars.get(1).equals(url)) {
                    previewWithVlc(item, vars.get(1), true);
                } else {
                    failPreview();
                }
            }
        };
        handler.postDelayed(previewWatchdog, 8000);
    }

    private void failPreview() {
        stopVlcPreview();
        if (previewCover != null) previewCover.setVisibility(View.VISIBLE);
        if (previewSurface != null) previewSurface.setVisibility(View.GONE);
        if (previewView != null) previewView.setVisibility(View.VISIBLE);
        if (previewLoading != null) previewLoading.setVisibility(View.GONE);
        if (previewMeta != null) {
            previewMeta.setText("Prévia não abriu neste canal — "
                + "OK tenta em tela cheia.");
        }
    }

    private void stopVlcPreview() {
        if (previewVlc != null) {
            try {
                IVLCVout vout = previewVlc.getVLCVout();
                if (vout.areViewsAttached()) vout.detachViews();
            } catch (Throwable ignored) {}
            try { previewVlc.stop(); } catch (Throwable ignored) {}
            try { previewVlc.release(); } catch (Throwable ignored) {}
            previewVlc = null;
        }
        previewVlcPlaying = false;
    }

    private void stopPreview() {
        previewGeneration++;
        if (previewStallCheck != null) handler.removeCallbacks(previewStallCheck);
        if (pendingPreview != null) handler.removeCallbacks(pendingPreview);
        if (previewWatchdog != null) handler.removeCallbacks(previewWatchdog);
        stopVlcPreview();
        if (previewLibVlc != null) {
            try { previewLibVlc.release(); } catch (Throwable ignored) {}
            previewLibVlc = null;
        }
        if (previewPlayer != null) {
            previewPlayer.stop();
            previewPlayer.release();
            previewPlayer = null;
        }
        if (previewLoading != null) previewLoading.setVisibility(View.GONE);
    }

    private int parseColorExtra(String name, int fallback) {
        try {
            String value = getIntent().getStringExtra(name);
            return value != null ? Color.parseColor(value) : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private String accentHex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    private String readFile(String name) {
        try {
            File f = new File(getFilesDir(), name);
            if (!f.exists()) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), StandardCharsets.UTF_8))) {
                char[] buf = new char[16384];
                int n;
                while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
            }
            String text = sb.toString();
            return "catalog.json".equals(name)
                ? BeeNativeStore.decryptCatalog(text) : text;
        } catch (Exception e) {
            return null;
        }
    }


    private static class ParsedCatalog {
        List<Item> all = new ArrayList<>();
        Map<String, Source> sources = new HashMap<>();
        Map<String, Double> history = new HashMap<>();
    }

    private static ParsedCatalog parseCatalogJson(String catalog) throws Exception {
        ParsedCatalog out = new ParsedCatalog();
        if (catalog == null) return out;
        JSONObject root = new JSONObject(catalog);
        JSONArray items = root.optJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.optJSONObject(i);
                if (o == null) continue;
                Item it = new Item();
                it.id = o.optString("id");
                it.kind = o.optString("kind");
                it.name = o.optString("name");
                it.url = o.optString("url");
                it.logo = o.optString("logo");
                it.category = o.optString("category", "Sem categoria");
                it.tvgId = o.optString("tvgId");
                it.year = o.optString("year");
                it.rating = o.optString("rating");
                it.description = o.optString("description");
                it.sourceId = o.optString("sourceId");
                it.seriesId = o.optString("seriesId");
                JSONArray cp = o.optJSONArray("copies");
                if (cp != null && cp.length() > 1) {
                    it.copies = new ArrayList<>();
                    for (int j = 0; j < cp.length(); j++) {
                        JSONObject c = cp.optJSONObject(j);
                        if (c != null) it.copies.add(new String[]{
                            c.optString("label", "Padrão"), c.optString("url")});
                    }
                }
                out.all.add(it);
            }
        }
        JSONArray srcs = root.optJSONArray("sources");
        if (srcs != null) {
            for (int i = 0; i < srcs.length(); i++) {
                JSONObject o = srcs.optJSONObject(i);
                if (o == null) continue;
                Source src = new Source();
                src.id = o.optString("id");
                src.type = o.optString("type");
                src.url = o.optString("url");
                src.username = o.optString("username");
                src.password = o.optString("password");
                out.sources.put(src.id, src);
            }
        }
        JSONArray hist = root.optJSONArray("history");
        if (hist != null) {
            for (int i = 0; i < hist.length(); i++) {
                JSONObject o = hist.optJSONObject(i);
                if (o != null) {
                    out.history.put(o.optString("itemId"),
                        o.optDouble("position", 0));
                }
            }
        }
        return out;
    }

    private static Map<String, List<String[]>> parseEpgJson(String epgJson)
            throws Exception {
        Map<String, List<String[]>> out = new HashMap<>();
        if (epgJson == null) return out;
        JSONObject root = new JSONObject(epgJson);
        JSONArray names = root.names();
        if (names != null) {
            for (int i = 0; i < names.length(); i++) {
                String key = names.optString(i);
                JSONArray programs = root.optJSONArray(key);
                if (programs == null) continue;
                List<String[]> list = new ArrayList<>();
                for (int j = 0; j < programs.length(); j++) {
                    JSONArray prog = programs.optJSONArray(j);
                    if (prog != null && prog.length() >= 3) {
                        list.add(new String[]{prog.optString(0),
                            String.valueOf(prog.optLong(1)),
                            String.valueOf(prog.optLong(2))});
                    }
                }
                out.put(key, list);
            }
        }
        return out;
    }

    private static String readFileFrom(File dir, String name) {
        try {
            File f = new File(dir, name);
            if (!f.exists()) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), StandardCharsets.UTF_8))) {
                char[] buf = new char[16384];
                int n;
                while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
            }
            String text = sb.toString();
            return "catalog.json".equals(name)
                ? BeeNativeStore.decryptCatalog(text) : text;
        } catch (Exception e) {
            return null;
        }
    }

    private static long stampOf(File dir, String name) {
        File f = new File(dir, name);
        return f.exists() ? f.lastModified() ^ (f.length() << 1) : 0L;
    }

    private static volatile boolean preloading = false;

    /** Carrega catalogo + guia em segundo plano assim que o app abre
     *  (tela de perfis/home), pra entrar em TV AO VIVO/FILMES/SERIES
     *  sem esperar o parse de dezenas de milhares de itens. */
    public static void preload(android.content.Context ctx) {
        preload(ctx, null);
    }

    public static void preload(android.content.Context ctx, Runnable onCatalogReady) {
        if (ctx == null) return;
        if (preloading) {
            if (onCatalogReady != null) {
                new Thread(() -> {
                    while (preloading) {
                        try { Thread.sleep(80); } catch (Exception ignored) {}
                    }
                    onCatalogReady.run();
                }, "bee-preload-wait").start();
            }
            return;
        }
        final File dir = ctx.getFilesDir();
        final long catalogStamp = stampOf(dir, "catalog.json");
        final long epgStamp = stampOf(dir, "epg.json");
        if (cachedAll != null && catalogStamp == cachedCatalogStamp
                && cachedEpg != null && epgStamp == cachedEpgStamp) {
            if (onCatalogReady != null) onCatalogReady.run();
            return;
        }
        preloading = true;
        new Thread(() -> {
            try {
                if (cachedAll == null || catalogStamp != cachedCatalogStamp) {
                    ParsedCatalog pc =
                        parseCatalogJson(readFileFrom(dir, "catalog.json"));
                    cachedAll = pc.all;
                    cachedSourcesMap = pc.sources;
                    cachedCatalogHistory = pc.history;
                    cachedCatalogStamp = catalogStamp;
                }
            } catch (Exception ignored) {
            } finally {
                preloading = false;
                if (onCatalogReady != null) onCatalogReady.run();
            }
            // Guia depois, sem disputar CPU com a abertura das secoes.
            if (cachedEpg == null || epgStamp != cachedEpgStamp) {
                Thread epgThread = new Thread(() -> {
                    try {
                        cachedEpg = parseEpgJson(readFileFrom(dir, "epg.json"));
                        cachedEpgStamp = epgStamp;
                    } catch (Exception ignored) {}
                }, "bee-preload-epg");
                epgThread.setPriority(Thread.MIN_PRIORITY);
                epgThread.start();
            }
        }, "bee-preload").start();
    }

    private void loadData() {
        io.execute(() -> {
            try {
                long catalogStamp = fileStamp("catalog.json");
                if (cachedAll != null && catalogStamp == cachedCatalogStamp) {
                    all = cachedAll;
                    sources = cachedSourcesMap;
                    if (cachedCatalogHistory != null) {
                        historyPos.putAll(cachedCatalogHistory);
                    }
                } else {
                    ParsedCatalog pc = parseCatalogJson(readFile("catalog.json"));
                    all = pc.all;
                    sources = pc.sources;
                    historyPos.putAll(pc.history);
                    cachedAll = pc.all;
                    cachedSourcesMap = pc.sources;
                    cachedCatalogHistory = pc.history;
                    cachedCatalogStamp = catalogStamp;
                }
                String histJson = readFile("history.json");
                if (histJson != null) {
                    historyPos.clear();
                    JSONArray histArr = new JSONArray(histJson);
                    for (int i = 0; i < histArr.length(); i++) {
                        JSONObject o = histArr.optJSONObject(i);
                        if (o != null) historyPos.put(o.optString("itemId"), o.optDouble("position", 0));
                    }
                }
                String favs = readFile("favorites.json");
                if (favs != null) {
                    JSONArray arr = new JSONArray(favs);
                    for (int i = 0; i < arr.length(); i++) favorites.add(arr.optString(i));
                }
                // Filme/serie nao usa guia: nao parseia o epg.json
                // (era isso que segurava Filmes ~9s no spinner).
                if ("live".equals(kind)) {
                    long epgStamp = fileStamp("epg.json");
                    if (cachedEpg != null && epgStamp == cachedEpgStamp) {
                        epg = cachedEpg;
                    } else {
                        epg = new HashMap<>();
                        io.execute(() -> {
                            Map<String, List<String[]>> parsed;
                            try {
                                parsed = parseEpgJson(readFile("epg.json"));
                            } catch (Exception e) {
                                parsed = new HashMap<>();
                            }
                            cachedEpg = parsed;
                            cachedEpgStamp = epgStamp;
                            final Map<String, List<String[]>> ready = parsed;
                            handler.post(() -> {
                                epg = ready;
                                if (previewItem != null) buildEpgRows(previewItem);
                            });
                        });
                    }
                }
            } catch (Exception ignored) {}
            handler.post(this::onDataReady);
        });
    }

    // Lista+categorias de cada secao guardadas: reentrar em Filmes
    // nao refaz o laco de 32 mil itens na thread da tela.
    private static final java.util.Map<String, Object[]> kindCache =
        new java.util.HashMap<>();
    private static long kindCacheStamp = -1L;

    private void onDataReady() {
        loading.setVisibility(View.GONE);
        boolean cacheable = "live".equals(kind) || "movie".equals(kind)
            || "series".equals(kind);
        if (cacheable && kindCacheStamp == cachedCatalogStamp
                && kindCache.containsKey(kind)) {
            Object[] hit = kindCache.get(kind);
            kindItems = (List<Item>) hit[0];
            categories = (List<String>) hit[1];
            categoryCounts.clear();
            categoryCounts.putAll((Map<String, Integer>) hit[2]);
            categoryAdapter.notifyDataSetChanged();
            applyFilter();
            grid.post(() -> {
                RecyclerView.ViewHolder vh = grid.findViewHolderForAdapterPosition(0);
                if (vh != null) vh.itemView.requestFocus();
                else categoryList.requestFocus();
            });
            return;
        }
        kindItems = new ArrayList<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Item it : all) {
            boolean include;
            if ("favorites".equals(kind)) include = favorites.contains(it.id);
            else if ("history".equals(kind)) include = historyPos.containsKey(it.id);
            else if ("search".equals(kind)) include = !"episode".equals(it.kind);
            else include = kind.equals(it.kind);
            if (!include) continue;
            kindItems.add(it);
            counts.merge(prettyCategory(it.category), 1, Integer::sum);
        }
        if ("history".equals(kind)) {
            kindItems.sort((a, b) -> Double.compare(
                historyPos.getOrDefault(b.id, 0.0), historyPos.getOrDefault(a.id, 0.0)));
        }
        categoryCounts.clear();
        categoryCounts.putAll(counts);
        categories = new ArrayList<>();
        categories.add("Todas");
        categories.add("★ Favoritos");
        List<String> sorted = new ArrayList<>(counts.keySet());
        sorted.sort(String::compareToIgnoreCase);
        categories.addAll(sorted);
        categoryAdapter.notifyDataSetChanged();
        if (cacheable) {
            if (kindCacheStamp != cachedCatalogStamp) {
                kindCache.clear();
                kindCacheStamp = cachedCatalogStamp;
            }
            kindCache.put(kind, new Object[]{kindItems, categories,
                new LinkedHashMap<>(categoryCounts)});
        }
        applyFilter();
        grid.post(() -> {
            RecyclerView.ViewHolder vh = grid.findViewHolderForAdapterPosition(0);
            if (vh != null) vh.itemView.requestFocus();
            else categoryList.requestFocus();
        });
    }

    private void scheduleFilter(long delayMs) {
        if (pendingFilter != null) handler.removeCallbacks(pendingFilter);
        pendingFilter = this::applyFilter;
        handler.postDelayed(pendingFilter, delayMs);
    }

    private void applyFilter() {
        List<Item> out = new ArrayList<>();
        for (Item it : kindItems) {
            if ("★ Favoritos".equals(currentCategory)) {
                if (!favorites.contains(it.id)) continue;
            } else if (!"Todas".equals(currentCategory)
                    && !currentCategory.equals(prettyCategory(it.category))) {
                continue;
            }
            if (!query.isEmpty() && !it.name.toLowerCase(Locale.ROOT).contains(query)) continue;
            out.add(it);
        }
        if (sortAZ) out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        gridAdapter.setItems(out);
        if (grid.getLayoutManager() instanceof LinearLayoutManager) {
            ((LinearLayoutManager) grid.getLayoutManager())
                .scrollToPositionWithOffset(0, 0);
        } else {
            grid.scrollToPosition(0);
        }
        if ("live".equals(kind) && !out.isEmpty()) {
            schedulePreview(out.get(0));
        } else if ("live".equals(kind)) {
            stopPreview();
            previewItem = null;
            if (previewName != null) previewName.setText("Nenhum canal aqui");
            if (previewMeta != null) {
                previewMeta.setText("Troca a categoria ou limpa a pesquisa.");
            }
            if (epgBox != null) epgBox.removeAllViews();
        }
        headerCount.setText(out.isEmpty()
            ? ("favorites".equals(kind) || "★ Favoritos".equals(currentCategory)
                ? "nenhum favorito ainda — segura o OK num canal, filme ou série pra favoritar"
                : "history".equals(kind)
                    ? "nada assistido ainda — o que tu assistir aparece aqui pra continuar"
                    : "nada aqui — troca a categoria ou limpa a pesquisa")
            : fmt(out.size()) + " itens  •  segura OK pra favoritar ★");
        if (subTitle != null) subTitle.setText(query.isEmpty()
            ? prettyCategory(currentCategory) : "Busca: " + query);
    }

    /** Um AGORA so (o mais especifico) e proximos sem sobrepor. */
    static java.util.List<String[]> dedupePrograms(
            java.util.List<String[]> upcoming, long now) {
        String[] current = null;
        for (String[] prog : upcoming) {
            long start = safeLong(prog[1]);
            long stop = safeLong(prog[2]);
            if (start <= now && now < stop
                    && (current == null || start > safeLong(current[1]))) {
                current = prog;
            }
        }
        java.util.List<String[]> out = new ArrayList<>();
        long cursor = now;
        if (current != null) {
            out.add(current);
            cursor = safeLong(current[2]);
        }
        for (String[] prog : upcoming) {
            long start = safeLong(prog[1]);
            long stop = safeLong(prog[2]);
            if (stop <= cursor || start < cursor - 60000) continue;
            boolean dup = false;
            for (String[] kept : out) {
                long keptStart = safeLong(kept[1]);
                long keptStop = safeLong(kept[2]);
                if (start < keptStop && stop > keptStart) {
                    dup = true; break;
                }
            }
            if (dup) continue;
            out.add(prog);
            cursor = stop;
            if (out.size() >= 4) break;
        }
        return out;
    }

    private String nowNext(Item it) {
        if (!"live".equals(it.kind) || it.tvgId == null || it.tvgId.isEmpty()) return null;
        List<String[]> programs = epg.get(it.tvgId);
        if (programs == null) return null;
        long now = System.currentTimeMillis();
        String[] best = null;
        for (String[] p : programs) {
            long start = safeLong(p[1]);
            long stop = safeLong(p[2]);
            if (start <= now && now < stop
                    && (best == null || start > Long.parseLong(best[1]))) best = p;
        }
        return best != null ? "Agora: " + best[0] : null;
    }

    private String qualityOf(String name) {
        String n = name.toUpperCase(Locale.ROOT);
        if (n.contains("4K") || n.contains("UHD")) return "4K";
        if (n.contains("FHD") || n.contains("1080")) return "FHD";
        if (n.contains(" HD") || n.contains("720")) return "HD";
        if (n.contains(" SD") || n.contains("480")) return "SD";
        return null;
    }

    private void loadPosterLarge(ImageView view, String url) {
        if (url == null || url.isEmpty()) return;
        String big = url.replaceAll("(image\\.tmdb\\.org/t/p/)(w\\d+|original)/",
            "$1w500/");
        view.setTag(big);
        Bitmap cached = imageCache.get(big);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        io.execute(() -> {
            Bitmap bmp = downloadBitmap(big, 420, 630);
            if (bmp != null) imageCache.put(big, bmp);
            handler.post(() -> {
                if (big.equals(view.getTag()) && bmp != null) {
                    view.setImageBitmap(bmp);
                }
            });
        });
    }

    private void loadImage(ImageView view, String url) {
        if (url == null || url.isEmpty()) {
            view.setImageDrawable(null);
            view.setTag(null);
            return;
        }
        String thumb = url.replaceAll("(image\\.tmdb\\.org/t/p/)(w\\d+|original)/", "$1w342/");
        view.setTag(thumb);
        Bitmap cached = imageCache.get(thumb);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(null);
        if (!imageInFlight.add(thumb)) return;
        io.execute(() -> {
            try {
                // Passou rapido pela lista: a capa nem esta mais na tela,
                // nao gasta rede/memoria baixando o que ninguem vai ver.
                if (!thumb.equals(view.getTag())) return;
                Bitmap bmp = downloadBitmap(thumb);
                if (bmp != null) imageCache.put(thumb, bmp);
                handler.post(() -> {
                    if (thumb.equals(view.getTag()) && bmp != null) {
                        view.setImageBitmap(bmp);
                    }
                });
            } finally {
                imageInFlight.remove(thumb);
            }
        });
    }

    private Bitmap downloadBitmap(String url) {
        return downloadBitmap(url, 342, 513);
    }

    private Bitmap downloadBitmap(String url, int minW, int minH) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("User-Agent", "BUMBLEE BEE TV (Android)");
            try (InputStream in = conn.getInputStream()) {
                byte[] data = readAll(in);
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
                int sample = 1;
                while (bounds.outWidth / (sample * 2) >= minW && bounds.outHeight / (sample * 2) >= minH) {
                    sample *= 2;
                }
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
                Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                // Realce so na capa grande do detalhe; miniatura da grade
                // nao paga a copia extra (era metade do pico de memoria).
                return minW > 342 ? enhanceBitmap(bmp) : bmp;
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Realce leve de contraste/cor: capa de painel vem lavada. */
    private Bitmap enhanceBitmap(Bitmap bmp) {
        if (bmp == null || bmp.getWidth() > 900) return bmp;
        try {
            Bitmap out = Bitmap.createBitmap(bmp.getWidth(), bmp.getHeight(),
                Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(out);
            android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
            cm.setSaturation(1.10f);
            float contrast = 1.07f;
            float translate = (-0.5f * contrast + 0.5f) * 255f;
            android.graphics.ColorMatrix cc = new android.graphics.ColorMatrix(
                new float[]{contrast,0,0,0,translate, 0,contrast,0,0,translate,
                    0,0,contrast,0,translate, 0,0,0,1,0});
            cc.postConcat(cm);
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setColorFilter(new android.graphics.ColorMatrixColorFilter(cc));
            canvas.drawBitmap(bmp, 0, 0, paint);
            return out;
        } catch (Throwable t) { return bmp; }
    }

    private byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > 3_000_000) break;
        }
        return out.toByteArray();
    }

    // ---------- Detalhes (tela cheia estilo referencia, cores da abelha) ----------
    private static class DetailViews {
        ImageView backdrop;
        ImageView poster;
        TextView stars;
        TextView date;
        TextView genre;
        TextView cast;
        TextView synopsis;
        TextView director;
    }

    private TextView detailText(String text, int color, float size, boolean bold) {
        TextView v = new TextView(this);
        v.setText(text != null ? text : "");
        v.setTextColor(color);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setShadowLayer(5, 0, 1, Color.BLACK);
        return v;
    }

    private Button smallPill(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setFocusable(true);
        b.setBackground(rounded(Color.parseColor("#CC161616"), 99, LINE, 1));
        b.setPadding(dp(16), dp(7), dp(16), dp(7));
        b.setOnFocusChangeListener((v, hasFocus) -> {
            b.setBackground(hasFocus ? yellowGradient(99)
                : rounded(Color.parseColor("#CC161616"), 99, LINE, 1));
            b.setTextColor(hasFocus ? Color.BLACK : Color.WHITE);
        });
        return b;
    }

    private String starsText(String rating) {
        if (rating == null || rating.trim().isEmpty()) return "";
        try {
            double value = Double.parseDouble(rating.trim().replace(',', '.'));
            if (value <= 0) return "";
            int filled = (int) Math.round(Math.min(10, value));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(i < filled ? "★" : "☆");
            sb.append("  (").append(rating.trim()).append(")");
            return sb.toString();
        } catch (Exception e) {
            return "★ " + rating.trim();
        }
    }

    private void openDetail(Item item) {
        detailItem = item;
        detailOverlay.removeAllViews();
        detailOverlay.setVisibility(View.VISIBLE);
        boolean isSeries = "series".equals(item.kind);
        boolean isLive = "live".equals(item.kind);

        FrameLayout stage = new FrameLayout(this);
        stage.setBackground(new BeeBackdrop(this));

        DetailViews dv = new DetailViews();
        dv.backdrop = new ImageView(this);
        dv.backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        dv.backdrop.setAlpha(0.62f);
        stage.addView(dv.backdrop, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loadBackdrop(dv.backdrop, item.logo);

        View scrimSide = new View(this);
        scrimSide.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{0xD9000000, 0x26000000}));
        stage.addView(scrimSide, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View scrimBottom = new View(this);
        scrimBottom.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.BOTTOM_TOP,
            new int[]{0xE6000000, 0x00000000}));
        stage.addView(scrimBottom, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(isSeries
            ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        content.setPadding(dp(34), dp(isSeries ? 18 : 26), dp(34), dp(18));
        if (isSeries) dv.backdrop.setAlpha(0.34f);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(isSeries
            ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);

        dv.poster = new ImageView(this);
        dv.poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        dv.poster.setBackground(rounded(PANEL2, 10, Color.TRANSPARENT, 0));
        clipRounded(dv.poster, 10);
        loadPosterLarge(dv.poster, item.logo);
        topRow.addView(dv.poster, new LinearLayout.LayoutParams(
            dp(isSeries ? 126 : 168), dp(isSeries ? 189 : 252)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(isSeries ? 0 : dp(24), isSeries ? dp(12) : 0, 0, 0);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(isSeries
            ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        titleRow.setGravity(isSeries ? Gravity.START : Gravity.CENTER_VERTICAL);
        TextView title = detailText(item.name, Color.WHITE, isSeries ? 23 : 31, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleRow.addView(title, isSeries
            ? new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
            : new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button fav = smallPill(favorites.contains(item.id) ? "★ Favorito" : "☆ Favoritar");
        fav.setId(9103);
        fav.setOnClickListener(v -> {
            if (favorites.contains(item.id)) favorites.remove(item.id);
            else favorites.add(item.id);
            persistFavorites();
            fav.setText(favorites.contains(item.id) ? "★ Favorito" : "☆ Favoritar");
            gridAdapter.notifyDataSetChanged();
            if ("★ Favoritos".equals(currentCategory)) applyFilter();
        });
        if (isSeries) titleRow.addView(fav);
        info.addView(titleRow);

        dv.stars = detailText(starsText(item.rating), accent2, 16, true);
        dv.stars.setPadding(0, dp(6), 0, 0);
        dv.stars.setVisibility(dv.stars.getText().length() > 0 ? View.VISIBLE : View.GONE);
        info.addView(dv.stars);

        StringBuilder dateLine = new StringBuilder();
        if (item.year != null && !item.year.isEmpty()) dateLine.append(item.year);
        String q = qualityOf(item.name);
        if (q != null) {
            if (dateLine.length() > 0) dateLine.append("   •   ");
            dateLine.append(q);
        }
        if (isLive) {
            String nn = nowNext(item);
            if (nn != null) {
                if (dateLine.length() > 0) dateLine.append("   •   ");
                dateLine.append(nn);
            }
        }
        dv.date = detailText(dateLine.toString(), BLUE, 14, true);
        dv.date.setPadding(0, dp(4), 0, 0);
        info.addView(dv.date);

        dv.genre = detailText(prettyCategory(item.category),
            Color.parseColor("#C9F2D8"), 14, false);
        dv.genre.setPadding(0, dp(6), 0, 0);
        info.addView(dv.genre);

        dv.cast = detailText("", BLUE, 14, false);
        dv.cast.setMaxLines(isSeries ? 1 : 2);
        dv.cast.setEllipsize(android.text.TextUtils.TruncateAt.END);
        dv.cast.setPadding(0, dp(3), 0, 0);
        dv.cast.setVisibility(View.GONE);
        info.addView(dv.cast);

        dv.synopsis = detailText(
            item.description != null && !item.description.isEmpty()
                ? item.description : "",
            Color.parseColor("#F0F0F0"), 15, false);
        dv.synopsis.setMaxLines(isSeries ? 4 : 6);
        dv.synopsis.setEllipsize(android.text.TextUtils.TruncateAt.END);
        dv.synopsis.setLineSpacing(0, 1.15f);
        dv.synopsis.setPadding(0, dp(8), 0, 0);
        info.addView(dv.synopsis);

        dv.director = detailText("", 0xFFA8A8A8, 14, false);
        dv.director.setPadding(0, dp(8), 0, 0);
        dv.director.setVisibility(View.GONE);
        info.addView(dv.director);

        topRow.addView(info, isSeries
            ? new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
            : new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (isSeries) {
            content.addView(topRow, new LinearLayout.LayoutParams(
                dp(300), ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            content.addView(topRow);
        }

        if (isSeries) {
            LinearLayout rightCol = new LinearLayout(this);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.setPadding(dp(28), 0, 0, 0);
            content.addView(rightCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            android.widget.HorizontalScrollView seasonScroll =
                new android.widget.HorizontalScrollView(this);
            seasonScroll.setHorizontalScrollBarEnabled(false);
            seasonScroll.setFocusable(false);
            LinearLayout seasonRow = new LinearLayout(this);
            seasonRow.setOrientation(LinearLayout.HORIZONTAL);
            seasonRow.setPadding(0, dp(10), 0, dp(6));
            seasonScroll.addView(seasonRow);
            rightCol.addView(seasonScroll);

            LinearLayout seriesPlayRow = new LinearLayout(this);
            seriesPlayRow.setOrientation(LinearLayout.HORIZONTAL);
            seriesPlayRow.setGravity(Gravity.CENTER_VERTICAL);
            Button seriesPlay = new Button(this);
            seriesPlay.setId(9104);
            seriesPlay.setText("▶   ASSISTIR");
            seriesPlay.setTextSize(16);
            seriesPlay.setTypeface(Typeface.DEFAULT_BOLD);
            seriesPlay.setLetterSpacing(0.10f);
            seriesPlay.setAllCaps(false);
            seriesPlay.setTextColor(Color.BLACK);
            seriesPlay.setFocusable(true);
            seriesPlay.setBackground(yellowGradient(12));
            seriesPlay.setOnFocusChangeListener((v, hasFocus) -> {
                GradientDrawable d = yellowGradient(12);
                if (hasFocus) d.setStroke(dp(3), Color.WHITE);
                seriesPlay.setBackground(d);
            });
            seriesPlayRow.addView(seriesPlay,
                new LinearLayout.LayoutParams(dp(340), dp(48)));
            TextView hint = detailText(
                "↑ temporadas   •   ↓ episódios   •   segurar OK marca assistido",
                0xFFBDBDBD, 13, false);
            hint.setPadding(dp(18), 0, 0, 0);
            seriesPlayRow.addView(hint);
            LinearLayout.LayoutParams sprLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            sprLp.bottomMargin = dp(8);
            rightCol.addView(seriesPlayRow, sprLp);

            RecyclerView episodes = new RecyclerView(this);
            episodes.setFocusable(false);
            episodes.setDescendantFocusability(
                ViewGroup.FOCUS_AFTER_DESCENDANTS);
            episodes.setLayoutManager(new LinearLayoutManager(this));
            EpisodeAdapter epAdapter = new EpisodeAdapter();
            epAdapter.seriesName = item.name;
            episodes.setAdapter(epAdapter);
            rightCol.addView(episodes, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            TextView loadingEps = detailText("Carregando episódios…", 0xFFA8A8A8, 15, false);
            loadingEps.setPadding(0, dp(10), 0, 0);
            seasonRow.addView(loadingEps);
            fav.requestFocus();

            loadSeriesDetail(item, (eps, infoJson) -> {
                applyDetailInfo(item, dv, infoJson);
                seasonRow.removeAllViews();
                if (eps.isEmpty()) {
                    seasonRow.addView(detailText("Sem episódios neste painel.",
                        0xFFA8A8A8, 15, false));
                    return;
                }
                // Ordem canonica temporada/episodio, venha como vier do painel.
                eps.sort((a, b) -> a.season != b.season
                    ? Integer.compare(a.season, b.season)
                    : Integer.compare(a.num, b.num));
                java.util.TreeSet<Integer> seasons = new java.util.TreeSet<>();
                for (Episode ep : eps) seasons.add(ep.season);
                List<Button> chips = new ArrayList<>();
                final int[] selectedSeasonBox = {seasons.first()};
                for (int season : seasons) {
                    Button chip = new Button(this);
                    int count = 0;
                    for (Episode e2 : eps) if (e2.season == season) count++;
                    chip.setText("TEMPORADA " + season + "  •  " + count + " eps");
                    chip.setTextSize(13);
                    chip.setTypeface(Typeface.DEFAULT_BOLD);
                    chip.setAllCaps(false);
                    chip.setFocusable(true);
                    chip.setId(9200 + chips.size());
                    chip.setNextFocusDownId(9104);
                    if (!chips.isEmpty()) {
                        chip.setNextFocusLeftId(9200 + chips.size() - 1);
                        chips.get(chips.size() - 1).setNextFocusRightId(chip.getId());
                    }
                    chip.setPadding(dp(18), dp(9), dp(18), dp(9));
                    LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                    chipLp.rightMargin = dp(10);
                    chip.setLayoutParams(chipLp);
                    Runnable selectSeason = () -> {
                        selectedSeasonBox[0] = season;
                        for (Button c : chips) styleSeasonChip(c, c == chip, c.hasFocus());
                        List<Episode> filtered = new ArrayList<>();
                        for (Episode ep : eps) if (ep.season == season) filtered.add(ep);
                        epAdapter.setEpisodes(filtered);
                        epAdapter.allEpisodes = eps;
                        // Botao principal acompanha a temporada escolhida:
                        // primeiro nao assistido dela (ou o primeiro).
                        Episode target = filtered.isEmpty() ? null : filtered.get(0);
                        for (Episode ep : filtered) {
                            if (!BeeNativeStore.isEpisodeWatched(
                                    watched(), epKey(item.id, ep))) { target = ep; break; }
                        }
                        Button pb = detailOverlay.findViewById(9104);
                        if (pb != null && target != null) {
                            final Episode t = target;
                            JSONObject wo = watched().optJSONObject(epKey(item.id, t));
                            boolean started = wo != null && wo.optDouble("pos", 0) > 30;
                            pb.setText((started ? "\u25B6   CONTINUAR T" : "\u25B6   ASSISTIR T")
                                + t.season + " E" + t.num);
                            pb.setOnClickListener(v -> playEpisode(item, t, eps));
                            pb.setNextFocusUpId(chip.getId());
                        }
                    };
                    chip.setOnClickListener(v -> {
                        selectSeason.run();
                        episodes.post(() -> {
                            RecyclerView.ViewHolder vh =
                                episodes.findViewHolderForAdapterPosition(0);
                            if (vh != null) vh.itemView.requestFocus();
                        });
                    });
                    // focar o chip já troca a temporada (controle remoto)
                    chip.setOnFocusChangeListener((v, hasFocus) -> {
                        if (hasFocus) selectSeason.run();
                        else styleSeasonChip(chip, season == selectedSeasonBox[0], false);
                    });
                    chips.add(chip);
                    seasonRow.addView(chip);
                }
                // Continuar = a partir do ULTIMO episodio mexido (ts),
                // nao do primeiro buraco antigo: quem ja esta na T2 nao
                // pode reabrir na T1 por um episodio velho nao assistido.
                Episode lastEp = null;
                long lastTs = -1;
                for (Episode ep : eps) {
                    JSONObject wo = watched().optJSONObject(epKey(item.id, ep));
                    if (wo == null) continue;
                    long ts = wo.optLong("ts", 0);
                    if (ts > lastTs && (wo.optDouble("pos", 0) > 30
                            || BeeNativeStore.isEpisodeWatched(watched(), epKey(item.id, ep)))) {
                        lastTs = ts;
                        lastEp = ep;
                    }
                }
                Episode nextEp = null;
                if (lastEp != null
                        && !BeeNativeStore.isEpisodeWatched(watched(), epKey(item.id, lastEp))) {
                    nextEp = lastEp; // comecado e nao terminado: continua ele
                } else if (lastEp != null) {
                    boolean after = false;
                    for (Episode ep : eps) {
                        if (ep == lastEp) { after = true; continue; }
                        if (after && !BeeNativeStore.isEpisodeWatched(
                                watched(), epKey(item.id, ep))) { nextEp = ep; break; }
                    }
                }
                if (nextEp == null && lastEp == null) {
                    for (Episode ep : eps) {
                        if (!BeeNativeStore.isEpisodeWatched(watched(), epKey(item.id, ep))) {
                            nextEp = ep; break;
                        }
                    }
                }
                final Episode nextFinal = nextEp;
                final boolean hasHistory = lastEp != null;
                Button playBtn = detailOverlay.findViewById(9104);
                if (playBtn != null && nextFinal != null) {
                    JSONObject nwo = watched().optJSONObject(epKey(item.id, nextFinal));
                    boolean started = hasHistory
                        || (nwo != null && nwo.optDouble("pos", 0) > 30);
                    playBtn.setText((started ? "▶   CONTINUAR T" : "▶   ASSISTIR T")
                        + nextFinal.season + " E" + nextFinal.num);
                    playBtn.setOnClickListener(v -> playEpisode(item, nextFinal, eps));
                } else if (playBtn != null) {
                    playBtn.setText("✓   SÉRIE ASSISTIDA — REVER DO INÍCIO");
                    playBtn.setOnClickListener(v -> {
                        if (!eps.isEmpty()) playEpisode(item, eps.get(0), eps);
                    });
                }
                int firstSeason = nextFinal != null ? nextFinal.season : seasons.first();
                int chipIdx = 0;
                selectedSeasonBox[0] = firstSeason;
                for (int season : seasons) {
                    Button c = chips.get(chipIdx++);
                    styleSeasonChip(c, season == firstSeason, false);
                    if (season == firstSeason) {
                        Button pb = detailOverlay.findViewById(9104);
                        if (pb != null) pb.setNextFocusUpId(c.getId());
                    }
                }
                List<Episode> filtered = new ArrayList<>();
                for (Episode ep : eps) if (ep.season == firstSeason) filtered.add(ep);
                epAdapter.setEpisodes(filtered);
                epAdapter.allEpisodes = eps;
                int focusIdx = 0;
                if (nextFinal != null) {
                    for (int i = 0; i < filtered.size(); i++) {
                        if (filtered.get(i) == nextFinal) { focusIdx = i; break; }
                    }
                }
                final int focusPos = focusIdx;
                episodes.post(() -> {
                    episodes.scrollToPosition(focusPos);
                    episodes.postDelayed(() -> {
                        RecyclerView.ViewHolder vh =
                            episodes.findViewHolderForAdapterPosition(focusPos);
                        if (vh != null) vh.itemView.requestFocus();
                        else {
                            RecyclerView.ViewHolder vh0 =
                                episodes.findViewHolderForAdapterPosition(0);
                            if (vh0 != null) vh0.itemView.requestFocus();
                        }
                    }, 120);
                });
            });
        } else {
            View spacer = new View(this);
            content.addView(spacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            Button play = new Button(this);
            play.setId(9104);
            if (isSeries) {
                play.setNextFocusUpId(9103);
                fav.setNextFocusDownId(9104);
            }
            play.setText(isLive ? "▶   ASSISTIR CANAL" : "▶   PLAY");
            play.setTextSize(18);
            play.setTypeface(Typeface.DEFAULT_BOLD);
            play.setLetterSpacing(0.12f);
            play.setAllCaps(false);
            play.setTextColor(Color.BLACK);
            play.setFocusable(true);
            play.setBackground(yellowGradient(12));
            play.setOnFocusChangeListener((v, hasFocus) -> {
                GradientDrawable d = yellowGradient(12);
                if (hasFocus) d.setStroke(dp(3), Color.WHITE);
                play.setBackground(d);
            });
            play.setOnClickListener(v -> playItem(item, item.url, 0));
            LinearLayout playRow = new LinearLayout(this);
            playRow.setOrientation(LinearLayout.HORIZONTAL);
            playRow.addView(play, new LinearLayout.LayoutParams(0, dp(54), 1f));
            Button favBig = smallPill(
                favorites.contains(item.id) ? "★ Favorito" : "☆ Favoritar");
            favBig.setTextSize(15);
            favBig.setPadding(dp(26), dp(14), dp(26), dp(14));
            favBig.setOnClickListener(v -> {
                fav.performClick();
                favBig.setText(favorites.contains(item.id)
                    ? "★ Favorito" : "☆ Favoritar");
            });
            LinearLayout.LayoutParams favBigLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(54));
            favBigLp.leftMargin = dp(14);
            playRow.addView(favBig, favBigLp);
            content.addView(playRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
            play.post(play::requestFocus);
            if (!isLive) {
                loadVodInfo(item, infoJson -> applyDetailInfo(item, dv, infoJson));
            }
        }

        stage.addView(content, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        detailOverlay.addView(stage, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void styleSeasonChip(Button chip, boolean selected, boolean focused) {
        // Foco tem que ser visivel: contorno branco grosso, diferente
        // do amarelo de "temporada selecionada" (antes eram iguais e
        // parecia que o foco nao subia pros chips).
        if (selected) {
            GradientDrawable d = yellowGradient(8);
            if (focused) d.setStroke(dp(3), Color.WHITE);
            chip.setBackground(d);
            chip.setTextColor(Color.BLACK);
        } else {
            chip.setBackground(rounded(
                Color.parseColor(focused ? "#E62A2A2A" : "#CC161616"), 8,
                focused ? Color.WHITE : LINE, focused ? dp(3) : 1));
            chip.setTextColor(Color.WHITE);
        }
    }

    /** Preenche elenco/diretor/genero/sinopse/fundo com o que o painel manda. */
    private void applyDetailInfo(Item item, DetailViews dv, JSONObject info) {
        if (info == null || detailItem != item) return;
        String backdrop = "";
        JSONArray backdrops = info.optJSONArray("backdrop_path");
        if (backdrops != null && backdrops.length() > 0) backdrop = backdrops.optString(0);
        if (backdrop.isEmpty()) backdrop = info.optString("backdrop_path");
        if (!backdrop.isEmpty()) loadBackdrop(dv.backdrop, backdrop);

        String cover = info.optString("movie_image");
        if (cover.isEmpty()) cover = info.optString("cover");
        if (!cover.isEmpty()) loadPosterLarge(dv.poster, cover);

        String rating = info.optString("rating");
        if (!rating.isEmpty()) {
            String stars = starsText(rating);
            if (!stars.isEmpty()) {
                dv.stars.setText(stars);
                dv.stars.setVisibility(View.VISIBLE);
            }
        }
        String release = info.optString("releasedate");
        if (release.isEmpty()) release = info.optString("releaseDate");
        String duration = info.optString("duration");
        StringBuilder dateLine = new StringBuilder();
        if (!release.isEmpty()) dateLine.append(release);
        else if (item.year != null && !item.year.isEmpty()) dateLine.append(item.year);
        if (!duration.isEmpty()) {
            if (dateLine.length() > 0) dateLine.append("   •   ");
            dateLine.append(duration);
        }
        String q = qualityOf(item.name);
        if (q != null) {
            if (dateLine.length() > 0) dateLine.append("   •   ");
            dateLine.append(q);
        }
        if (dateLine.length() > 0) dv.date.setText(dateLine.toString());

        String genre = info.optString("genre");
        if (!genre.isEmpty()) dv.genre.setText(genre);
        String cast = info.optString("cast");
        if (!cast.isEmpty()) {
            dv.cast.setText(cast);
            dv.cast.setVisibility(View.VISIBLE);
        }
        String plot = info.optString("plot");
        if (plot.isEmpty()) plot = info.optString("description");
        if (!plot.isEmpty()) dv.synopsis.setText(plot);
        String director = info.optString("director");
        if (!director.isEmpty()) {
            dv.director.setText(director);
            dv.director.setVisibility(View.VISIBLE);
        }
    }

    private void loadBackdrop(ImageView view, String url) {
        if (url == null || url.isEmpty()) return;
        String fetch = url.replaceAll("(image\\.tmdb\\.org/t/p/)(w\\d+|original)/", "$1w1280/");
        view.setTag(fetch);
        Bitmap cached = imageCache.get(fetch);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        io.execute(() -> {
            Bitmap bmp = downloadBitmap(fetch, 1280, 720);
            if (bmp != null) imageCache.put(fetch, bmp);
            handler.post(() -> {
                if (fetch.equals(view.getTag()) && bmp != null) view.setImageBitmap(bmp);
            });
        });
    }

    private String baseOf(Source src) {
        return src.url.replaceAll("/+$", "")
            .replaceAll("/(player_api|get|xmltv)\\.php.*$", "");
    }

    private JSONObject fetchJson(String api) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(api).openConnection();
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("User-Agent", "BUMBLEE BEE TV (Android)");
            try (InputStream in = conn.getInputStream()) {
                return new JSONObject(new String(readAll(in), StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private interface InfoCallback { void onInfo(JSONObject info); }

    private void loadVodInfo(Item item, InfoCallback cb) {
        Source src = sources.get(item.sourceId);
        if (src == null || src.url == null || src.username == null) return;
        String vodId = item.id != null && item.id.contains(":")
            ? item.id.substring(item.id.lastIndexOf(':') + 1) : "";
        if (!vodId.matches("\\d+")) return;
        io.execute(() -> {
            JSONObject info = null;
            try {
                String api = baseOf(src) + "/player_api.php?username="
                    + URLEncoder.encode(src.username, "UTF-8")
                    + "&password=" + URLEncoder.encode(
                        src.password != null ? src.password : "", "UTF-8")
                    + "&action=get_vod_info&vod_id=" + URLEncoder.encode(vodId, "UTF-8");
                JSONObject root = fetchJson(api);
                if (root != null) info = root.optJSONObject("info");
            } catch (Exception ignored) {}
            JSONObject result = info;
            handler.post(() -> cb.onInfo(result));
        });
    }

    private Button makeButton(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setTextColor(primary ? Color.BLACK : Color.WHITE);
        b.setBackground(primary ? yellowGradient(99) : rounded(PANEL2, 99, LINE, 1));
        b.setPadding(dp(22), dp(11), dp(22), dp(11));
        b.setOnFocusChangeListener((v, hasFocus) -> {
            if (primary) {
                GradientDrawable d = yellowGradient(99);
                if (hasFocus) d.setStroke(dp(3), Color.WHITE);
                b.setBackground(d);
            } else {
                b.setBackground(rounded(PANEL2, 99, hasFocus ? accent : LINE,
                    hasFocus ? 2 : 1));
                b.setTextColor(hasFocus ? accent2 : Color.WHITE);
            }
        });
        return b;
    }

    private static long safeLong(String v) {
        try { return Long.parseLong(v); } catch (Exception e) { return 0; }
    }

    private void closeDetail() {
        detailOverlay.setVisibility(View.GONE);
        detailOverlay.removeAllViews();
        detailItem = null;
        grid.requestFocus();
    }

    private interface EpisodesCallback { void onEpisodes(List<Episode> eps); }
    private interface SeriesCallback {
        void onSeries(List<Episode> eps, JSONObject info);
    }

    private void loadEpisodes(Item item, EpisodesCallback cb) {
        loadSeriesDetail(item, (eps, info) -> cb.onEpisodes(eps));
    }

    private void loadSeriesDetail(Item item, SeriesCallback cb) {
        Source src = sources.get(item.sourceId);
        if (src == null || src.url == null || src.username == null || item.seriesId == null
                || item.seriesId.isEmpty()) {
            cb.onSeries(new ArrayList<>(), null);
            return;
        }
        io.execute(() -> {
            List<Episode> out = new ArrayList<>();
            JSONObject[] infoBox = new JSONObject[1];
            try {
                String base = src.url.replaceAll("/+$", "")
                    .replaceAll("/(player_api|get|xmltv)\\.php.*$", "");
                String api = base + "/player_api.php?username=" + URLEncoder.encode(src.username, "UTF-8")
                    + "&password=" + URLEncoder.encode(src.password != null ? src.password : "", "UTF-8")
                    + "&action=get_series_info&series_id=" + URLEncoder.encode(item.seriesId, "UTF-8");
                HttpURLConnection conn = (HttpURLConnection) new URL(api).openConnection();
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(20000);
                conn.setRequestProperty("User-Agent", "BUMBLEE BEE TV (Android)");
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = new String(readAll(in), StandardCharsets.UTF_8);
                }
                JSONObject root = new JSONObject(body);
                infoBox[0] = root.optJSONObject("info");
                JSONObject seasons = root.optJSONObject("episodes");
                if (seasons != null) {
                    List<String> seasonKeys = new ArrayList<>();
                    JSONArray names = seasons.names();
                    if (names != null) {
                        for (int i = 0; i < names.length(); i++) seasonKeys.add(names.optString(i));
                    }
                    seasonKeys.sort((a, b) -> {
                        try { return Integer.compare(Integer.parseInt(a), Integer.parseInt(b)); }
                        catch (Exception e) { return a.compareTo(b); }
                    });
                    for (String sk : seasonKeys) {
                        JSONArray eps = seasons.optJSONArray(sk);
                        if (eps == null) continue;
                        for (int i = 0; i < eps.length(); i++) {
                            JSONObject e = eps.optJSONObject(i);
                            if (e == null) continue;
                            Episode ep = new Episode();
                            ep.season = e.optInt("season", parseIntSafe(sk, 1));
                            ep.num = e.optInt("episode_num", i + 1);
                            ep.title = e.optString("title", "Episódio " + ep.num);
                            String ext = e.optString("container_extension", "mp4");
                            ep.url = base + "/series/" + src.username + "/" + src.password
                                + "/" + e.optString("id") + "." + ext;
                            JSONObject epInfo = e.optJSONObject("info");
                            if (epInfo != null) {
                                ep.plot = epInfo.optString("plot");
                                ep.duration = epInfo.optString("duration");
                            }
                            out.add(ep);
                        }
                    }
                }
            } catch (Exception ignored) {}
            handler.post(() -> cb.onSeries(out, infoBox[0]));
        });
    }

    private int parseIntSafe(String s, int fallback) {
        try { return Integer.parseInt(s); } catch (Exception e) { return fallback; }
    }

    // ---------- Reproducao ----------
    private List<String> variantsOf(Item item, String url) {
        List<String> out = new ArrayList<>();
        if (!"live".equals(item.kind)) {
            out.add(url);
            return out;
        }
        if (url.matches("(?i).*\\.(m3u8|ts)(\\?.*)?$")) {
            // URL original primeiro: e a que a previa ja provou que abre.
            // Trocar a extensao antes gerava 404 e uma cadeia de tentativas
            // de ~8s ate a tela cheia abrir.
            out.add(url);
            String alt = url.matches("(?i).*\\.m3u8(\\?.*)?$")
                ? url.replaceAll("(?i)\\.m3u8(\\?.*)?$", ".ts$1")
                : url.replaceAll("(?i)\\.ts(\\?.*)?$", ".m3u8$1");
            if (!alt.equals(url)) out.add(alt);
            out.add(url.replaceAll("(?i)\\.(m3u8|ts)(\\?.*)?$", "$2"));
        } else if (url.contains("/live/")) {
            out.add(url);
            out.add(url + ".ts");
            out.add(url + ".m3u8");
        } else {
            out.add(url);
        }
        return out;
    }

    private void playItem(Item item, String url, int attempt) {
        playItem(item, url, attempt, null, null, 0, false);
    }

    private void playItem(Item item, String url, int attempt,
            String[] queueUrls, String[] queueTitles, int queueIndex, boolean triedVlc) {
        returnedFromPlayer = true;
        stopPreview();
        if ("live".equals(item.kind) && gridAdapter != null
                && gridAdapter.items != null && !gridAdapter.items.isEmpty()) {
            java.util.List<String> urls = new ArrayList<>();
            java.util.List<String> titles = new ArrayList<>();
            java.util.List<String> logos = new ArrayList<>();
            int index = 0;
            for (Item ch : gridAdapter.items) {
                if (!"live".equals(ch.kind)) continue;
                if (ch.id != null && ch.id.equals(item.id)) index = urls.size();
                urls.add(chosenUrl(ch));
                titles.add(ch.name);
                logos.add(ch.logo);
            }
            BeeVlcActivity.channelUrls = urls.toArray(new String[0]);
            BeeVlcActivity.channelTitles = titles.toArray(new String[0]);
            BeeVlcActivity.channelLogos = logos.toArray(new String[0]);
            BeeVlcActivity.channelStartIndex = index;
        }
        if ("live".equals(item.kind) && url.equals(item.url)) url = chosenUrl(item);
        final String playUrlFinal = url;
        List<String> variants = variantsOf(item, url);
        String chosen = variants.get(Math.min(attempt, variants.size() - 1));
        double resume = historyPos.getOrDefault(item.id, 0.0);
        if (item.id != null && item.id.contains("#s")) {
            JSONObject wo = watched().optJSONObject(item.id);
            if (wo != null && !BeeNativeStore.isEpisodeWatched(watched(), item.id)) {
                resume = wo.optDouble("pos", resume);
            } else if (wo != null) {
                resume = 0; // já assistido: rever do início
            }
        }
        String playerMode = getSharedPreferences("bee-native", MODE_PRIVATE)
            .getString("playerMode", "native");
        if (("vlc".equals(playerMode) || exoFailedFor(item))
                && (!triedVlc || exoFailedFor(item))) {
            BeeVlcActivity.callback = (pos, dur, end, err) ->
                handlePlayResult(item, playUrlFinal, attempt, variants.size(),
                    queueUrls, queueTitles, queueIndex, true, pos, dur, end, err);
            android.content.Intent vlcIntent =
                new android.content.Intent(this, BeeVlcActivity.class);
            vlcIntent.putExtra("url", chosen);
            vlcIntent.putExtra("isLive", "live".equals(item.kind));
            vlcIntent.putExtra("title", item.name);
            vlcIntent.putExtra("poster", item.logo);
            putCopies(vlcIntent, item);
            vlcIntent.putExtra("accent", accentHex(accent));
            vlcIntent.putExtra("accent2", accentHex(accent2));
            vlcIntent.putExtra("startMs",
                !"live".equals(item.kind) && resume > 10 ? Math.round(resume * 1000) : 0L);
            if (queueUrls != null) {
                if (pendingQueueKeys != null)
                    vlcIntent.putExtra("queueKeys", pendingQueueKeys);
                vlcIntent.putExtra("queueUrls", queueUrls);
                vlcIntent.putExtra("queueTitles", queueTitles);
                vlcIntent.putExtra("queueIndex", queueIndex);
            }
            vlcIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(vlcIntent);
            overridePendingTransition(0, 0);
            return;
        }
        BeePlayerActivity.callback = (positionMs, durationMs, ended, error) ->
            handlePlayResult(item, playUrlFinal, attempt, variants.size(),
                queueUrls, queueTitles, queueIndex, triedVlc,
                positionMs, durationMs, ended, error);
        android.content.Intent intent = new android.content.Intent(this, BeePlayerActivity.class);
        intent.putExtra("url", chosen);
        intent.putExtra("isLive", "live".equals(item.kind));
        intent.putExtra("title", item.name);
        intent.putExtra("poster", item.logo);
        putCopies(intent, item);
        intent.putExtra("accent", accentHex(accent));
        intent.putExtra("accent2", accentHex(accent2));
        android.content.SharedPreferences nativePrefs =
            getSharedPreferences("bee-native", MODE_PRIVATE);
        intent.putExtra("buffer", nativePrefs.getString("buffer", "normal"));
        intent.putExtra("startMs",
            !"live".equals(item.kind) && resume > 10 ? Math.round(resume * 1000) : 0L);
        if (queueUrls != null) {
            if (pendingQueueKeys != null)
                intent.putExtra("queueKeys", pendingQueueKeys);
            intent.putExtra("queueUrls", queueUrls);
            intent.putExtra("queueTitles", queueTitles);
            intent.putExtra("queueIndex", queueIndex);
        }
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        overridePendingTransition(0, 0);
    }

    private void handlePlayResult(Item item, String url, int attempt, int variantCount,
            String[] queueUrls, String[] queueTitles, int queueIndex, boolean triedVlc,
            long positionMs, long durationMs, boolean ended, String error) {
        if (error != null) {
            if (attempt < variantCount - 1) {
                playItem(item, url, attempt + 1, queueUrls, queueTitles, queueIndex, triedVlc);
            } else if (!triedVlc) {
                // Nativo recusou nesta fonte: lembra pra ir direto no VLC.
                getSharedPreferences("bee-native", MODE_PRIVATE).edit()
                    .putBoolean("exoFailed3-" + item.sourceId, true).apply();
                // ExoPlayer nao abriu: tenta o motor VLC antes de desistir.
                Toast.makeText(this, "Tentando o motor VLC...", Toast.LENGTH_SHORT).show();
                BeeVlcActivity.callback = (pos, dur, end, err) ->
                    handlePlayResult(item, url, attempt, variantCount,
                        queueUrls, queueTitles, queueIndex, true, pos, dur, end, err);
                android.content.Intent intent =
                    new android.content.Intent(this, BeeVlcActivity.class);
                intent.putExtra("url", url);
                intent.putExtra("isLive", "live".equals(item.kind));
                intent.putExtra("title", item.name);
                intent.putExtra("poster", item.logo);
        intent.putExtra("accent", accentHex(accent));
        intent.putExtra("accent2", accentHex(accent2));
                intent.putExtra("startMs", 0L);
                if (queueUrls != null) {
                    intent.putExtra("queueUrls", queueUrls);
                    intent.putExtra("queueTitles", queueTitles);
                    intent.putExtra("queueIndex", queueIndex);
                }
                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION);
                startActivity(intent);
                overridePendingTransition(0, 0);
            } else {
                Toast.makeText(this,
                    "Não consegui reproduzir nem no motor VLC. Tenta outro canal/filme.",
                    Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (!"live".equals(item.kind) && positionMs > 5000) {
            double pos = positionMs / 1000.0;
            historyPos.put(item.id, pos);
            if (item.id != null && item.id.contains("#s")) {
                double dur = durationMs / 1000.0;
                BeeNativeStore.markEpisode(this, item.id,
                    ended && dur > 0 ? dur : pos, dur);
                watchedCache = null;
            }
            try {
                JSONObject play = new JSONObject();
                play.put("itemId", item.id);
                play.put("position", pos);
                play.put("duration", durationMs / 1000.0);
                plays.put(play);
            } catch (Exception ignored) {}
            persistHistoryEntry(item.id, pos, durationMs / 1000.0);
        }
    }

    private void playEpisode(Item series, Episode ep, List<Episode> all) {
        Item pseudo = new Item();
        pseudo.id = epKey(series.id, ep);
        pseudo.seriesId = series.id;
        pseudo.kind = "series";
        pseudo.name = series.name + " T" + ep.season + " E" + ep.num;
        pseudo.logo = series.logo;
        String[] queueUrls = null;
        String[] queueTitles = null;
        int queueIndex = 0;
        pendingQueueKeys = null;
        if (all != null && all.size() > 1) {
            queueUrls = new String[all.size()];
            queueTitles = new String[all.size()];
            pendingQueueKeys = new String[all.size()];
            for (int i = 0; i < all.size(); i++) {
                Episode e = all.get(i);
                queueUrls[i] = e.url;
                queueTitles[i] = series.name + " T" + e.season + " E" + e.num;
                pendingQueueKeys[i] = epKey(series.id, e);
                if (e == ep) queueIndex = i;
            }
        }
        playItem(pseudo, ep.url, 0, queueUrls, queueTitles, queueIndex, false);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (detailOverlay != null
                && detailOverlay.getVisibility() == View.VISIBLE
                && event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
            int direction = 0;
            switch (event.getKeyCode()) {
                case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                    direction = View.FOCUS_LEFT; break;
                case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                    direction = View.FOCUS_RIGHT; break;
                case android.view.KeyEvent.KEYCODE_DPAD_UP:
                    direction = View.FOCUS_UP; break;
                case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                    direction = View.FOCUS_DOWN; break;
                default:
                    break;
            }
            if (direction != 0) {
                View focused = getCurrentFocus();
                // Dentro da lista de episódios quem manda é o RecyclerView:
                // interceptar aqui travava a rolagem (próximo item fora da tela).
                for (View v = focused; v != null; v = v.getParent() instanceof View
                        ? (View) v.getParent() : null) {
                    if (v instanceof RecyclerView) return super.dispatchKeyEvent(event);
                }
                View next = null;
                if (focused != null) {
                    next = android.view.FocusFinder.getInstance()
                        .findNextFocus(detailOverlay, focused, direction);
                }
                if (next != null) next.requestFocus();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (detailOverlay.getVisibility() == View.VISIBLE) {
            closeDetail();
            return;
        }
        finishWithResult();
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopPreview();
    }

    private void finishWithResult() {
        if (finished) return;
        finished = true;
        stopPreview();
        try {
            JSONObject result = new JSONObject();
            JSONArray favs = new JSONArray();
            for (String f : favorites) favs.put(f);
            result.put("favorites", favs);
            result.put("plays", plays);
            ResultCallback cb = callback;
            callback = null;
            if (cb != null) cb.onResult(result.toString());
        } catch (Exception ignored) {}
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onDestroy() {
        if (!finished && callback != null) {
            ResultCallback cb = callback;
            callback = null;
            cb.onResult("{}");
        }
        io.shutdownNow();
        super.onDestroy();
    }

    // ---------- Adapters ----------
    private class CategoryAdapter extends RecyclerView.Adapter<CategoryAdapter.Holder> {
        class Holder extends RecyclerView.ViewHolder {
            TextView label;
            TextView count;
            Holder(View v) {
                super(v);
                label = v.findViewById(1);
                count = v.findViewById(2);
            }
        }

        @Override public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(BeeCatalogActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(12), dp(14), dp(12));
            row.setFocusable(true);
            row.setMinimumHeight(dp(72));
            row.setNextFocusRightId(9203);
            row.setBackground(rounded(Color.TRANSPARENT, 8, Color.TRANSPARENT, 0));
            TextView label = new TextView(BeeCatalogActivity.this);
            label.setId(1);
            label.setTextColor(TEXT);
            label.setTextSize(15);
            label.setMaxLines(2);
            label.setLineSpacing(0, 1.1f);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView count = new TextView(BeeCatalogActivity.this);
            count.setId(2);
            count.setPadding(dp(8), dp(1), dp(8), dp(2));
            count.setBackground(rounded(Color.argb(40, Color.red(accent),
                Color.green(accent), Color.blue(accent)), 99, Color.TRANSPARENT, 0));
            count.setTextColor(MUTED);
            count.setTextSize(12);
            row.addView(count);
            return new Holder(row);
        }

        @Override public void onBindViewHolder(Holder holder, int position) {
            String cat = categories.get(position);
            holder.label.setText(prettyCategory(cat));
            int count;
            if ("Todas".equals(cat)) {
                count = kindItems.size();
            } else if ("★ Favoritos".equals(cat)) {
                count = 0;
                for (Item it : kindItems) if (favorites.contains(it.id)) count++;
            } else {
                count = categoryCounts.getOrDefault(cat, 0);
            }
            holder.count.setText("(" + fmt(count) + ")");
            boolean active = cat.equals(currentCategory);
            holder.label.setTextColor(active ? accent2 : TEXT);
            holder.label.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            holder.count.setTextColor(active ? Color.WHITE : MUTED);
            holder.count.setBackground(rounded(active
                ? BeeTheme.shade(accent, 64) : PANEL2, 99,
                active ? accent : LINE, 1));
            holder.count.setPadding(dp(9), dp(3), dp(9), dp(3));
            holder.itemView.setBackground(active
                ? rounded(BeeTheme.shade(accent, 40), 12, accent, 2)
                : rounded(Color.TRANSPARENT, 12, Color.TRANSPARENT, 0));
            holder.itemView.setOnClickListener(v -> selectCategory(cat));
            holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                v.setScaleX(hasFocus ? 1.02f : 1f);
                v.setScaleY(hasFocus ? 1.02f : 1f);
                v.setElevation(hasFocus ? dp(8) : 0);
                if (hasFocus) {
                    v.setBackground(active
                        ? rounded(BeeTheme.shade(accent, 56), 12, TEXT, 2)
                        : rounded(PANEL2, 12, accent, 2));
                    holder.label.setTextColor(active ? Color.WHITE : TEXT);
                    // Navegar nao seleciona: categoria so muda no OK.
                } else {
                    v.setBackground(active
                        ? rounded(BeeTheme.shade(accent, 40), 12, accent, 2)
                        : rounded(Color.TRANSPARENT, 12, Color.TRANSPARENT, 0));
                    holder.label.setTextColor(active ? accent2 : TEXT);
                }
            });
        }

        @Override public int getItemCount() { return categories.size(); }
    }

    /** Limpa nome de categoria do painel: "ANIMACAO | ANIMACAO" vira
     *  "ANIMACAO"; "SERIES | AMC+" na aba de series vira "AMC+". */
    private static final java.util.Map<String, String> prettyCache =
        new java.util.concurrent.ConcurrentHashMap<>();

    private String prettyCategory(String cat) {
        if (cat == null) return "";
        String hit = prettyCache.get(cat);
        if (hit != null) return hit;
        String out = prettyCategoryRaw(cat);
        prettyCache.put(cat, out);
        return out;
    }

    private String prettyCategoryRaw(String cat) {
        String[] parts = cat.split("\\|");
        java.util.List<String> clean = new java.util.ArrayList<>();
        for (String part : parts) {
            String t = part.trim();
            if (t.isEmpty()) continue;
            boolean dup = false;
            for (String existing : clean) {
                if (existing.equalsIgnoreCase(t)) { dup = true; break; }
            }
            if (!dup) clean.add(t);
        }
        if (clean.size() > 1) {
            String first = clean.get(0).toUpperCase(java.util.Locale.ROOT);
            if (first.equals("SERIES") || first.equals("SÉRIES")
                    || first.equals("FILMES") || first.equals("CANAIS")
                    || first.equals("LIVE") || first.equals("TV")) {
                clean.remove(0);
            }
        }
        return String.join(" · ", clean);
    }

    private void selectCategory(String cat) {
        if (cat.equals(currentCategory)) {
            // OK de novo na categoria ativa: entra na grade.
            grid.post(() -> {
                RecyclerView.ViewHolder vh = grid.findViewHolderForAdapterPosition(0);
                if (vh != null) vh.itemView.requestFocus();
            });
            return;
        }
        currentCategory = cat;
        if (!query.isEmpty()) {
            query = "";
            if (searchBox != null) {
                clearingSearch = true;
                searchBox.setText("");
                clearingSearch = false;
            }
        }
        categoryAdapter.notifyDataSetChanged();
        applyFilter();
        // notifyDataSetChanged derruba o foco (ia parar na pesquisa):
        // devolve o foco pra categoria escolhida.
        final int pos = categories.indexOf(cat);
        categoryList.post(() -> {
            RecyclerView.ViewHolder vh =
                categoryList.findViewHolderForAdapterPosition(pos);
            if (vh != null) vh.itemView.requestFocus();
        });
    }

    private class GridAdapter extends RecyclerView.Adapter<GridAdapter.Holder> {
        private List<Item> items = new ArrayList<>();

        void setItems(List<Item> newItems) {
            items = newItems;
            notifyDataSetChanged();
        }

        class Holder extends RecyclerView.ViewHolder {
            ImageView poster;
            TextView badge;
            TextView title;
            TextView sub;
            TextView star;
            long longDownAt = 0;
            boolean longDone = false;
            Holder(View v) {
                super(v);
                poster = v.findViewById(1);
                badge = v.findViewById(2);
                title = v.findViewById(3);
                sub = v.findViewById(4);
                star = v.findViewById(5);
            }
        }

        @Override public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            if ("live".equals(kind)) return createChannelRow();
            LinearLayout card = new LinearLayout(BeeCatalogActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setFocusable(true);
            card.setPadding(dp(6), dp(6), dp(6), dp(8));
            card.setBackground(rounded(Color.TRANSPARENT, 14, Color.TRANSPARENT, 0));
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            card.setLayoutParams(lp);

            FrameLayout art = new FrameLayout(BeeCatalogActivity.this);
            ImageView poster = new ImageView(BeeCatalogActivity.this);
            poster.setId(1);
            poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            poster.setBackground(rounded(PANEL2, 12, Color.TRANSPARENT, 0));
            clipRounded(poster, 12);
            int artHeight = dp(162);
            art.addView(poster, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, artHeight));
            TextView badge = new TextView(BeeCatalogActivity.this);
            badge.setId(2);
            badge.setTextColor(Color.BLACK);
            badge.setTextSize(9);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setBackground(rounded(accent, 5, Color.TRANSPARENT, 0));
            badge.setPadding(dp(6), dp(1), dp(6), dp(1));
            FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
            badgeLp.setMargins(dp(7), dp(7), 0, 0);
            art.addView(badge, badgeLp);
            TextView star = new TextView(BeeCatalogActivity.this);
            star.setId(5);
            star.setText("☆");
            star.setTextColor(TEXT);
            star.setTextSize(13);
            star.setGravity(Gravity.CENTER);
            GradientDrawable starBg = new GradientDrawable();
            starBg.setShape(GradientDrawable.OVAL);
            starBg.setColor(Color.parseColor("#66000000"));
            star.setBackground(starBg);
            FrameLayout.LayoutParams starLp = new FrameLayout.LayoutParams(dp(27), dp(27),
                Gravity.TOP | Gravity.END);
            starLp.setMargins(0, dp(7), dp(7), 0);
            art.addView(star, starLp);
            card.addView(art);

            TextView title = new TextView(BeeCatalogActivity.this);
            title.setId(3);
            title.setTextColor(TEXT);
            title.setTextSize(13f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setMaxLines(2);
            title.setMinLines(2);
            title.setLineSpacing(0, 1.1f);
            title.setPadding(dp(2), dp(7), dp(2), 0);
            card.addView(title);

            TextView sub = new TextView(BeeCatalogActivity.this);
            sub.setId(4);
            sub.setTextColor(MUTED);
            sub.setTextSize(10.5f);
            sub.setAllCaps(true);
            sub.setLetterSpacing(0.06f);
            sub.setPadding(dp(2), dp(1), dp(2), 0);
            sub.setMaxLines(2);
            sub.setMinHeight(dp(22));
            card.addView(sub);
            return new Holder(card);
        }

        private Holder createChannelRow() {
            LinearLayout row = new LinearLayout(BeeCatalogActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setFocusable(true);
            row.setId(940000 + (++channelRowSeq % 9000));
            row.setNextFocusRightId(row.getId());
            row.setPadding(dp(12), dp(9), dp(12), dp(9));
            row.setBackground(rounded(Color.TRANSPARENT, 12, Color.TRANSPARENT, 0));
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(2), dp(3), dp(2), dp(3));
            row.setLayoutParams(lp);

            ImageView logo = new ImageView(BeeCatalogActivity.this);
            logo.setId(1);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo.setPadding(dp(7), dp(6), dp(7), dp(6));
            logo.setBackground(rounded(PANEL, 8, LINE, 1));
            clipRounded(logo, 8);
            row.addView(logo, new LinearLayout.LayoutParams(dp(80), dp(48)));

            LinearLayout texts = new LinearLayout(BeeCatalogActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(14), 0, dp(8), 0);
            TextView title = new TextView(BeeCatalogActivity.this);
            title.setId(3);
            title.setTextColor(TEXT);
            title.setTextSize(15);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setMaxLines(2);
            title.setLineSpacing(0, 1.05f);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(title);
            TextView sub = new TextView(BeeCatalogActivity.this);
            sub.setId(4);
            sub.setTextColor(MUTED);
            sub.setTextSize(12);
            sub.setMaxLines(1);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(sub);
            row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView badge = new TextView(BeeCatalogActivity.this);
            badge.setId(2);
            badge.setTextColor(Color.BLACK);
            badge.setTextSize(10);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            row.addView(badge);
            TextView star = new TextView(BeeCatalogActivity.this);
            star.setId(5);
            star.setTextSize(16);
            star.setPadding(dp(10), 0, 0, 0);
            row.addView(star);
            return new Holder(row);
        }

        private void toggleFavorite(Item item, Holder holder) {
            boolean nowFav;
            if (favorites.contains(item.id)) {
                favorites.remove(item.id);
                nowFav = false;
            } else {
                favorites.add(item.id);
                nowFav = true;
            }
            persistFavorites();
            holder.star.setText("★");
            holder.star.setTextColor(accent);
            holder.star.setVisibility(nowFav ? View.VISIBLE : View.GONE);
            holder.star.setScaleX(1.35f);
            holder.star.setScaleY(1.35f);
            holder.star.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
            Toast.makeText(BeeCatalogActivity.this,
                nowFav ? "★ " + item.name + " nos favoritos"
                    : item.name + " removido dos favoritos",
                Toast.LENGTH_SHORT).show();
            if (categoryAdapter != null) categoryAdapter.notifyDataSetChanged();
            if ("favorites".equals(kind) && !nowFav) applyFilter();
            holder.itemView.post(() -> holder.itemView.requestFocus());
        }

        @Override public void onBindViewHolder(Holder holder, int position) {
            Item item = items.get(position);
            holder.itemView.setOnKeyListener((v, keyCode, event) -> {
                if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP
                        && event.getAction() == android.view.KeyEvent.ACTION_DOWN
                        && holder.getAdapterPosition() == 0) {
                    View pb = detailOverlay != null
                        ? detailOverlay.findViewById(9104) : null;
                    if (pb != null) { pb.requestFocus(); return true; }
                }
                if (keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER
                        && keyCode != android.view.KeyEvent.KEYCODE_ENTER
                        && keyCode != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    return false;
                }
                if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        holder.longDownAt = event.getDownTime();
                        holder.longDone = false;
                    } else if (!holder.longDone
                            && (event.getEventTime() - holder.longDownAt > 450
                            || (event.getFlags()
                                & android.view.KeyEvent.FLAG_LONG_PRESS) != 0)) {
                        holder.longDone = true;
                        toggleFavorite(item, holder);
                    }
                    return true;
                }
                if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                    if (!holder.longDone) v.performClick();
                    holder.longDone = false;
                    return true;
                }
                return false;
            });
            loadImage(holder.poster, item.logo);
            String q = qualityOf(item.name);
            if (q != null) {
                holder.badge.setText(q);
                int badgeColor = "4K".equals(q) ? BLUE
                    : "FHD".equals(q) ? Color.parseColor("#2ECC71")
                    : "HD".equals(q) ? accent : Color.parseColor("#8A8A8A");
                holder.badge.setBackground(rounded(badgeColor, 5, Color.TRANSPARENT, 0));
                holder.badge.setTextColor("4K".equals(q) ? Color.WHITE : Color.BLACK);
                holder.badge.setVisibility(View.VISIBLE);
            } else {
                holder.badge.setVisibility(View.GONE);
            }
            boolean fav = favorites.contains(item.id);
            holder.star.setText("★");
            holder.star.setTextColor(accent);
            holder.star.setVisibility(fav ? View.VISIBLE : View.GONE);
            holder.title.setText(item.name);
            String nn = nowNext(item);
            holder.sub.setText(nn != null ? nn
                : prettyCategory(item.category) + (item.year != null && !item.year.isEmpty() ? " • " + item.year : ""));
            if ("live".equals(kind)) {
                holder.itemView.setOnClickListener(v -> playItem(item, item.url, 0));
                holder.itemView.setOnLongClickListener(v -> {
                    if (favorites.contains(item.id)) favorites.remove(item.id);
                    else favorites.add(item.id);
                    persistFavorites();
                    Toast.makeText(BeeCatalogActivity.this,
                        favorites.contains(item.id)
                            ? "★ " + item.name + " nos favoritos"
                            : item.name + " removido dos favoritos",
                        Toast.LENGTH_SHORT).show();
                    notifyDataSetChanged();
                    if (previewItem == item) schedulePreview(item);
                    return true;
                });
                holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                    GradientDrawable epFocus = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{BeeTheme.surface2(BeeCatalogActivity.this),
                        BeeTheme.surface(BeeCatalogActivity.this)});
                epFocus.setCornerRadius(dp(12));
                epFocus.setStroke(dp(2), accent);
                v.setBackground(hasFocus ? epFocus
                        : rounded(Color.TRANSPARENT, 12, Color.TRANSPARENT, 0));
                    holder.title.setTextColor(hasFocus ? accent2 : TEXT);
                    holder.sub.setTextColor(hasFocus ? Color.parseColor("#333333") : MUTED);
                    if (hasFocus) schedulePreview(item);
                });
            } else {
                holder.itemView.setOnClickListener(v -> {
                    if ("live".equals(item.kind)) playItem(item, item.url, 0);
                    else openDetail(item);
                });
                // Segurar o OK em cima do filme/serie favorita (e desfavorita).
                holder.itemView.setOnLongClickListener(v -> {
                    boolean nowFav;
                    if (favorites.contains(item.id)) {
                        favorites.remove(item.id);
                        nowFav = false;
                    } else {
                        favorites.add(item.id);
                        nowFav = true;
                    }
                    persistFavorites();
                    holder.star.setText(nowFav ? "★" : "☆");
                    holder.star.setTextColor(nowFav ? accent : TEXT);
                    holder.star.setScaleX(1.35f);
                    holder.star.setScaleY(1.35f);
                    holder.star.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
                    Toast.makeText(BeeCatalogActivity.this,
                        nowFav ? "★ " + item.name + " nos favoritos"
                            : item.name + " removido dos favoritos",
                        Toast.LENGTH_SHORT).show();
                    if (categoryAdapter != null) categoryAdapter.notifyDataSetChanged();
                    if ("favorites".equals(kind) && !nowFav) applyFilter();
                    return true;
                });
                holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                    v.setBackground(rounded(hasFocus ? PANEL2
                            : Color.TRANSPARENT, 14,
                        hasFocus ? accent : Color.TRANSPARENT, hasFocus ? 2 : 0));
                    v.setScaleX(hasFocus ? 1.045f : 1f);
                    v.setScaleY(hasFocus ? 1.045f : 1f);
                    v.setElevation(hasFocus ? dp(16) : dp(2));
                    holder.title.setTextColor(hasFocus ? accent2 : TEXT);
                });
            }
        }

        @Override public int getItemCount() { return items.size(); }
    }

    private class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.Holder> {
        private List<Episode> episodes = new ArrayList<>();
        List<Episode> allEpisodes = new ArrayList<>();
        String seriesName = "";

        void setEpisodes(List<Episode> eps) {
            episodes = eps;
            notifyDataSetChanged();
        }

        class Holder extends RecyclerView.ViewHolder {
            TextView title;
            TextView plot;
            TextView meta;
            Holder(View v) {
                super(v);
                title = v.findViewById(1);
                plot = v.findViewById(2);
                meta = v.findViewById(3);
            }
        }

        @Override public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(BeeCatalogActivity.this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(16), dp(8), dp(16), dp(8));
            row.setFocusable(true);
            row.setBackground(rounded(Color.parseColor("#B3161616"), 10,
                Color.TRANSPARENT, 0));
            TextView title = new TextView(BeeCatalogActivity.this);
            title.setId(1);
            title.setTextColor(Color.WHITE);
            title.setTextSize(15.5f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(title);
            TextView plot = new TextView(BeeCatalogActivity.this);
            plot.setId(2);
            plot.setTextColor(Color.parseColor("#E2E2E2"));
            plot.setTextSize(13);
            plot.setMaxLines(1);
            plot.setEllipsize(android.text.TextUtils.TruncateAt.END);
            plot.setPadding(0, dp(3), 0, 0);
            row.addView(plot);
            TextView meta = new TextView(BeeCatalogActivity.this);
            meta.setId(3);
            meta.setTextColor(accent2);
            meta.setTextSize(12);
            meta.setTypeface(Typeface.DEFAULT_BOLD);
            meta.setLetterSpacing(0.08f);
            meta.setPadding(0, dp(5), 0, 0);
            row.addView(meta);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(3), 0, dp(3));
            row.setLayoutParams(lp);
            return new Holder(row);
        }

        @Override public void onBindViewHolder(Holder holder, int position) {
            Episode ep = episodes.get(position);
            String epName = ep.title != null ? ep.title.trim() : "";
            int dash = epName.lastIndexOf(" - ");
            if (dash >= 0 && epName.length() > dash + 3) epName = epName.substring(dash + 3);
            if (epName.toLowerCase(Locale.ROOT).contains("epis")) epName = "";
            if (epName.matches("(?i)S\\d{1,2}E\\d{1,3}")) epName = "";
            if (epName.isEmpty()) epName = "Epis\u00F3dio " + ep.num;
            holder.title.setText("E" + ep.num + "  \u2014  " + epName);
            holder.plot.setText(ep.plot != null && !ep.plot.isEmpty()
                ? ep.plot : "Temporada " + ep.season + " \u2022 Epis\u00F3dio " + ep.num);
            holder.plot.setVisibility(View.VISIBLE);
            String key = detailItem != null ? epKey(detailItem.id, ep) : "";
            boolean done = BeeNativeStore.isEpisodeWatched(watched(), key);
            JSONObject wo = watched().optJSONObject(key);
            double wpos = wo != null ? wo.optDouble("pos", 0) : 0;
            double wdur = wo != null ? wo.optDouble("dur", 0) : 0;
            if (done) {
                holder.title.setText("✓  " + holder.title.getText());
            }
            String status = done ? "✓ ASSISTIDO"
                : wpos > 30 ? "▶ CONTINUAR EM " + fmtClock(wpos)
                    + (wdur > 0 ? " DE " + fmtClock(wdur)
                        + "  (" + Math.round(100 * wpos / wdur) + "%)" : "")
                : "";
            String durTxt = "";
            if (ep.duration != null && !ep.duration.isEmpty()
                    && !"00:00:00".equals(ep.duration.trim())) {
                String[] parts = ep.duration.trim().split(":");
                try {
                    int mins = parts.length == 3
                        ? Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1])
                        : Integer.parseInt(parts[0]);
                    if (mins > 0) durTxt = mins + " min";
                } catch (Exception ignored) { durTxt = ep.duration.trim(); }
            }
            if (durTxt.isEmpty()) durTxt = "T" + ep.season + " E" + ep.num;
            holder.meta.setText(durTxt
                + (status.isEmpty() ? "" : "    \u2022    " + status));
            holder.meta.setVisibility(View.VISIBLE);
            holder.meta.setTextColor(done ? Color.parseColor("#4ADE80")
                : wpos > 30 ? 0xFFFFC400 : 0xFFBDBDBD);
            holder.itemView.setAlpha(done ? 0.72f : 1f);
            Runnable toggleWatched = () -> {
                BeeNativeStore.setEpisodeWatched(BeeCatalogActivity.this, key, !done);
                watchedCache = null;
                Toast.makeText(BeeCatalogActivity.this,
                    !done ? "Episódio marcado como assistido ✓"
                          : "Episódio desmarcado",
                    Toast.LENGTH_SHORT).show();
                int pos = holder.getAdapterPosition();
                if (pos >= 0) notifyItemChanged(pos);
            };
            holder.itemView.setOnLongClickListener(v -> {
                toggleWatched.run();
                return true;
            });
            // D-pad: segurar OK nao dispara long-click; detectar na tecla
            // e consumir o soltar pra nao tocar o episodio nem sair.
            final long[] downAt = {0};
            final boolean[] longDone = {false};
            holder.itemView.setOnKeyListener((v, keyCode, event) -> {
                if (keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER
                        && keyCode != android.view.KeyEvent.KEYCODE_ENTER) {
                    return false;
                }
                if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        downAt[0] = System.currentTimeMillis();
                        longDone[0] = false;
                    } else if (!longDone[0]
                            && System.currentTimeMillis() - downAt[0] > 600) {
                        longDone[0] = true;
                        toggleWatched.run();
                    }
                    return longDone[0];
                }
                if (event.getAction() == android.view.KeyEvent.ACTION_UP
                        && longDone[0]) {
                    return true;
                }
                return false;
            });
            holder.itemView.setOnClickListener(v -> {
                if (longDone[0]) { longDone[0] = false; return; }
                Item series = detailItem;
                if (series != null) {
                    playEpisode(series, ep,
                        allEpisodes.isEmpty() ? episodes : allEpisodes);
                }
            });
            holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                v.setBackground(hasFocus ? yellowGradient(12)
                    : rounded(Color.parseColor("#B3161616"), 10, Color.TRANSPARENT, 0));
                holder.title.setTextColor(hasFocus ? Color.BLACK : Color.WHITE);
                holder.plot.setTextColor(hasFocus ? Color.parseColor("#2A2A2A")
                    : Color.parseColor("#E2E2E2"));
                if (hasFocus) holder.meta.setTextColor(Color.parseColor("#333333"));
                else notifyItemChanged(holder.getAdapterPosition());
            });
        }

        @Override public int getItemCount() { return episodes.size(); }
    }
}
