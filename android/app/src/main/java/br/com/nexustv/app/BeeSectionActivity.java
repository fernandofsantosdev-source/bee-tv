package br.com.nexustv.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.net.URL;
import java.util.List;
import java.util.Locale;

/**
 * Telas separadas do app nativo, cada coisa no seu lugar e tudo cabendo
 * numa tela so, sem rolar pra baixo:
 * CONTA = contas salvas + adicionar conta + perfis.
 * TEMAS = so temas. BUSCAR = so busca.
 * CONFIG = player/buffer/dados, sem adicionar conta aqui dentro.
 */
public class BeeSectionActivity extends Activity {
    private int accent;
    private String appliedTheme;
    private int accent2;
    private String mode = "account";
    private String loginType = "Xtream Codes";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView statusView;
    private FrameLayout content;
    private boolean syncing = false;
    private boolean confirmClearData = false;
    private BeeLanServer lanServer;
    private FrameLayout loadingOverlay;
    private TextView loadingStep;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        accent = BeeTheme.accent(this);
        accent2 = BeeTheme.accent2(this);
        appliedTheme = BeeTheme.id(this);
        mode = getIntent().getStringExtra("mode") != null
            ? getIntent().getStringExtra("mode") : "account";
        loginType = getIntent().getStringExtra("loginType") != null
            ? getIntent().getStringExtra("loginType") : "Xtream Codes";
        setContentView(buildLayout());
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!syncing && appliedTheme != null
                && !appliedTheme.equals(BeeTheme.id(this))) {
            recreate();
            overridePendingTransition(0, 0);
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("bee-native", MODE_PRIVATE);
    }

    private GradientDrawable rounded(int color, float radius, int stroke, int strokeW) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (strokeW > 0) d.setStroke(dp(strokeW), stroke);
        return d;
    }

    private GradientDrawable accentGradient(float radius) {
        GradientDrawable d = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, BeeTheme.isLight(this) ? new int[]{0xFFFFFFFF, 0xFFF0F0F4} : new int[]{BeeTheme.blend(accent, 0.10), BeeTheme.blend(accent, 0.46)});
        d.setCornerRadius(dp(radius));
        return d;
    }

    private TextView text(String value, int color, float size, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(color);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLineSpacing(0, 1.15f);
        return v;
    }

    private String titleForMode() {
        switch (mode) {
            case "themes": return "TEMAS";
            case "settings": return "CONFIGURAÇÕES";
            case "search": return "BUSCAR";
            case "profiles": return "PERFIS LOCAIS";
            case "wifi": return "ATUALIZAR PELO WI-FI";
            case "xtream": return "ADICIONAR " + loginType.toUpperCase(Locale.ROOT);
            case "m3u": return "ADICIONAR LISTA M3U";
            case "editlist": return "EDITAR LISTA";
            default: return "CONTA";
        }
    }

    private View buildLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(new BeeBackdrop(this));
        root.setPadding(dp(38), dp(22), dp(38), dp(24));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = text(titleForMode(), BeeTheme.text(this), 24, true);
        title.setLetterSpacing(0.14f);
        title.setPadding(0, 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statusView = text("", BeeTheme.muted(this), 14, false);
        statusView.setGravity(Gravity.END);
        header.addView(statusView, new LinearLayout.LayoutParams(
            dp(520), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(header);

        View divider = new View(this);
        divider.setBackgroundColor(BeeTheme.border(this));
        LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dividerLp.setMargins(0, dp(14), 0, dp(16));
        root.addView(divider, dividerLp);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private void render() {
        content.removeAllViews();
        View view;
        switch (mode) {
            case "themes": view = buildThemes(); break;
            case "settings": view = buildSettings(); break;
            case "search": view = buildSearch(); break;
            case "profiles": view = buildProfiles(); break;
            case "wifi": view = buildWifi(); break;
            case "xtream": view = buildXtreamLogin(); break;
            case "editlist": view = buildEditList(); break;
            case "m3u": view = buildM3uLogin(); break;
            default: view = buildAccount(); break;
        }
        content.addView(view, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.post(() -> {
            View selectedTheme = content.findViewWithTag("bee-selected-theme");
            View first = selectedTheme != null
                ? selectedTheme : firstFocusable(content);
            if (first != null) first.requestFocus();
        });
    }

    private View firstFocusable(View view) {
        if (view.isFocusable() && view.getVisibility() == View.VISIBLE) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = firstFocusable(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private void goBack() {
        if ("wifi".equals(mode)) {
            if (lanServer != null) lanServer.stop();
            mode = "settings";
            recreateWithMode();
        } else if ("xtream".equals(mode) || "m3u".equals(mode) || "profiles".equals(mode)
                || "editlist".equals(mode)) {
            mode = "account";
            recreateWithMode();
        } else {
            finish();
            overridePendingTransition(0, 0);
        }
    }

    private void recreateWithMode() {
        Intent intent = new Intent(this, BeeSectionActivity.class);
        intent.putExtra("mode", mode);
        intent.putExtra("loginType", loginType);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        overridePendingTransition(0, 0);
        finish();
    }

    private void openMode(String nextMode, String type) {
        Intent intent = new Intent(this, BeeSectionActivity.class);
        intent.putExtra("mode", nextMode);
        if (type != null) intent.putExtra("loginType", type);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        overridePendingTransition(0, 0);
    }

    @Override
    public void onBackPressed() {
        goBack();
    }

    @Override
    protected void onDestroy() {
        if (lanServer != null) lanServer.stop();
        super.onDestroy();
    }

    /** Atualizar o app pelo Wi-Fi, direto na tela nova (sem versao antiga). */
    private View buildWifi() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(44), dp(34), dp(44), dp(34));
        panel.setBackground(BeeTheme.surfaceGradient(this, 20,
            getResources().getDisplayMetrics().density));
        panel.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(12));

        TextView steps = text("1. No celular ou PC, no mesmo Wi-Fi da TV, abre o endereço abaixo.\n"
            + "2. Digita o PIN, escolhe o APK novo e envia.\n"
            + "3. Confirma a instalação aqui na TV. Tua conta e favoritos ficam.",
            Color.parseColor("#E8E8E8"), 16, false);
        steps.setGravity(Gravity.CENTER);
        steps.setLineSpacing(0, 1.35f);
        panel.addView(steps);

        TextView urlView = text("Abrindo o servidor na TV…", accent2, 30, true);
        urlView.setGravity(Gravity.CENTER);
        urlView.setPadding(0, dp(24), 0, 0);
        panel.addView(urlView);

        TextView pinLabel = text("PIN", Color.parseColor("#B8B8B8"), 13, true);
        pinLabel.setLetterSpacing(0.4f);
        pinLabel.setPadding(0, dp(20), 0, dp(6));
        panel.addView(pinLabel);
        TextView pinView = text("------", accent, 54, true);
        pinView.setGravity(Gravity.CENTER);
        pinView.setLetterSpacing(0.35f);
        pinView.setPadding(dp(34), dp(8), dp(34), dp(10));
        pinView.setBackground(rounded(BeeTheme.fieldBg(this), 16,
            BeeTheme.border(this), 1));
        panel.addView(pinView);

        ProgressBar progress = new ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgress(0);
        progress.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(dp(520), dp(14));
        progressLp.setMargins(0, dp(24), 0, 0);
        panel.addView(progress, progressLp);

        TextView wifiStatus = text("Esperando o envio… fica nesta tela.",
            Color.parseColor("#B8B8B8"), 15, false);
        wifiStatus.setGravity(Gravity.CENTER);
        wifiStatus.setPadding(0, dp(12), 0, 0);
        panel.addView(wifiStatus);

        wrap.addView(panel, new LinearLayout.LayoutParams(dp(860),
            ViewGroup.LayoutParams.WRAP_CONTENT));

        if (lanServer != null) lanServer.stop();
        lanServer = new BeeLanServer(this, new BeeLanServer.Listener() {
            @Override public void onProgress(int percent) {
                handler.post(() -> {
                    progress.setVisibility(View.VISIBLE);
                    progress.setProgress(percent);
                    wifiStatus.setText("Recebendo o APK… " + percent + "%");
                });
            }
            @Override public void onUploaded() {
                handler.post(() -> {
                    progress.setProgress(100);
                    wifiStatus.setText("Recebido! Confirma a instalação na tela da TV.");
                });
            }
            @Override public void onError(String message) {
                handler.post(() -> wifiStatus.setText("Deu erro: " + message));
            }
        });
        try {
            String url = lanServer.start();
            urlView.setText(url);
            pinView.setText(lanServer.pin());
        } catch (Throwable e) {
            urlView.setText("Não consegui abrir o servidor nesta TV.");
            wifiStatus.setText("Confere se a TV está no Wi-Fi e tenta de novo.");
        }
        statusView.setText("Voltar fecha o servidor.");
        return wrap;
    }

    // ---------------- Widgets que cabem na tela ----------------
    private LinearLayout tile(String icon, String label, String value,
                              View.OnClickListener click) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setFocusable(true);
        box.setClickable(true);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.setBackground(BeeTheme.surfaceGradient(this, 16,
            getResources().getDisplayMetrics().density));
        box.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(6));
        TextView iconView = text(icon, accent, 24, true);
        iconView.setGravity(Gravity.CENTER);
        GradientDrawable disc = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{BeeTheme.blend(accent, 0.68), BeeTheme.blend(accent, 0.84)});
        disc.setShape(GradientDrawable.OVAL);
        disc.setStroke(dp(1), BeeTheme.border(this));
        iconView.setBackground(disc);
        iconView.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(4));
        LinearLayout.LayoutParams discLp = new LinearLayout.LayoutParams(dp(54), dp(54));
        discLp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(iconView, discLp);
        TextView labelView = text(label, BeeTheme.text(this), 16, true);
        labelView.setGravity(Gravity.CENTER);
        labelView.setPadding(0, dp(6), 0, 0);
        box.addView(labelView);
        TextView valueView = text(value != null ? value : "",
            Color.parseColor("#B8B8B8"), 13, false);
        valueView.setGravity(Gravity.CENTER);
        valueView.setPadding(0, dp(3), 0, 0);
        valueView.setMaxLines(2);
        box.addView(valueView);
        box.setOnFocusChangeListener((v, hasFocus) -> {
            GradientDrawable focusedBg = accentGradient(16);
            focusedBg.setStroke(dp(2), Color.WHITE);
            box.setBackground(hasFocus ? focusedBg
                : BeeTheme.surfaceGradient(this, 16,
                    getResources().getDisplayMetrics().density));
            box.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : hasFocus ? dp(14) : dp(6));
            box.setScaleX(hasFocus ? 1.02f : 1f);
            box.setScaleY(hasFocus ? 1.02f : 1f);
            iconView.setTextColor(hasFocus ? Color.BLACK : accent);
            GradientDrawable discNow = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, hasFocus
                    ? new int[]{Color.argb(46, 0, 0, 0), Color.argb(28, 0, 0, 0)}
                    : new int[]{BeeTheme.blend(accent, 0.68),
                        BeeTheme.blend(accent, 0.84)});
            discNow.setShape(GradientDrawable.OVAL);
            discNow.setStroke(dp(1), hasFocus ? Color.argb(120, 255, 255, 255)
                : BeeTheme.border(this));
            iconView.setBackground(discNow);
            labelView.setTextColor(hasFocus ? Color.BLACK : BeeTheme.text(this));
            valueView.setTextColor(hasFocus ? Color.parseColor("#333333")
                : BeeTheme.muted(this));
        });
        box.setOnClickListener(click);
        return box;
    }

    private String appVersionLabel() {
        try {
            return "v" + getPackageManager()
                .getPackageInfo(getPackageName(), 0).versionName
                + " · app nativo";
        } catch (Exception e) {
            return "app nativo";
        }
    }

    private void addTile(GridLayout grid, View tile, int row, int col,
                         int rowSpan, int colSpan) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
            GridLayout.spec(row, rowSpan, 1f), GridLayout.spec(col, colSpan, 1f));
        lp.width = 0;
        lp.height = 0;
        lp.setMargins(dp(6), dp(6), dp(6), dp(6));
        tile.setLayoutParams(lp);
        grid.addView(tile);
    }

    private Button actionButton(String label, boolean primary,
                                View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(15.5f);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setAllCaps(false);
        button.setFocusable(true);
        button.setPadding(dp(24), dp(14), dp(24), dp(14));
        GradientDrawable primaryIdle = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{BeeTheme.blend(accent, 0.42), BeeTheme.blend(accent, 0.62)});
        primaryIdle.setCornerRadius(dp(12));
        primaryIdle.setStroke(dp(1), Color.argb(120, Color.red(accent2),
            Color.green(accent2), Color.blue(accent2)));
        button.setBackground(primary ? primaryIdle
            : rounded(BeeTheme.surface(this), 12,
                Color.argb(89, Color.red(accent2),
                    Color.green(accent2), Color.blue(accent2)), 1));
        button.setTextColor(BeeTheme.text(this));
        button.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                GradientDrawable d = primary ? accentGradient(12)
                    : rounded(Color.parseColor("#262626"), 12, accent, 2);
                if (primary) d.setStroke(dp(2), Color.WHITE);
                button.setBackground(d);
                button.setTextColor(primary ? Color.BLACK : BeeTheme.text(this));
            } else {
                GradientDrawable idle = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{BeeTheme.blend(accent, 0.42),
                        BeeTheme.blend(accent, 0.62)});
                idle.setCornerRadius(dp(12));
                idle.setStroke(dp(1), Color.argb(120, Color.red(accent2),
                    Color.green(accent2), Color.blue(accent2)));
                button.setBackground(primary ? idle
                    : rounded(BeeTheme.surface(this), 12,
                        Color.argb(89, Color.red(accent2),
                            Color.green(accent2), Color.blue(accent2)), 1));
                button.setTextColor(BeeTheme.text(this));
            }
        });
        button.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        button.setLayoutParams(lp);
        return button;
    }

    private EditText field(String hint, boolean password) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setHintTextColor(BeeTheme.muted(this));
        input.setTextColor(BeeTheme.text(this));
        input.setTextSize(16);
        input.setSingleLine(true);
        if (password) {
            input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        input.setBackground(rounded(BeeTheme.fieldBg(this), 12,
            Color.argb(89, Color.red(accent2),
                Color.green(accent2), Color.blue(accent2)), 1));
        input.setPadding(dp(18), dp(11), dp(18), dp(11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        input.setLayoutParams(lp);
        return input;
    }

    private LinearLayout centerPanel(int widthDp) {
        LinearLayout outer = new LinearLayout(this);
        outer.setGravity(Gravity.CENTER);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(28), dp(22), dp(28), dp(16));
        panel.setBackground(BeeTheme.surfaceGradient(this, 20,
            getResources().getDisplayMetrics().density));
        panel.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(12));
        outer.addView(panel, new LinearLayout.LayoutParams(
            dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT));
        outer.setTag(panel);
        return outer;
    }

    private LinearLayout panelOf(LinearLayout outer) {
        return (LinearLayout) outer.getTag();
    }

    // ---------------- CONTA ----------------
    private View buildAccount() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setPadding(0, 0, dp(18), 0);
        left.addView(text("CONTAS SALVAS", accent, 15, true));
        List<BeeNativeStore.Source> sources = BeeNativeStore.sources(this);
        if (sources.isEmpty()) {
            TextView empty = text("Nenhuma conta ainda.\nAdiciona do lado →",
                BeeTheme.muted(this), 16, false);
            empty.setPadding(0, dp(18), 0, 0);
            left.addView(empty);
        } else {
            int shown = 0;
            for (BeeNativeStore.Source source : sources) {
                if (shown >= 4) break;
                shown++;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(11), dp(10), dp(11));
                row.setBackground(rounded(BeeTheme.surface(this), 12,
                    BeeTheme.border(this), 1));
                String host = source.url;
                try {
                    host = new URL(source.url.matches("(?i)^https?://.*")
                        ? source.url : "http://" + source.url).getHost();
                } catch (Exception ignored) {}
                String user = source.username == null || source.username.isEmpty()
                    ? "" : "  •  " + mask(source.username);
                LinearLayout names = new LinearLayout(this);
                names.setOrientation(LinearLayout.VERTICAL);
                String shownName = source.label != null && !source.label.isEmpty()
                    ? source.label : typeLabel(source.type);
                TextView label = text("●  " + shownName, BeeTheme.text(this), 15.5f, true);
                label.setMaxLines(1);
                label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                names.addView(label);
                TextView sub = text(typeLabel(source.type) + "  •  " + host + user,
                    Color.parseColor("#B8B8B8"), 12.5f, false);
                sub.setMaxLines(1);
                sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                names.addView(sub);
                row.addView(names, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                Button edit = new Button(this);
                edit.setText("Editar");
                edit.setTextSize(12.5f);
                edit.setTypeface(Typeface.DEFAULT_BOLD);
                edit.setAllCaps(false);
                edit.setTextColor(accent2);
                edit.setFocusable(true);
                edit.setPadding(dp(14), dp(7), dp(14), dp(7));
                edit.setBackground(rounded(BeeTheme.surface(this), 99,
                    BeeTheme.border(this), 1));
                edit.setOnFocusChangeListener((v, hasFocus) -> {
                    edit.setBackground(hasFocus ? accentGradient(99)
                        : rounded(BeeTheme.surface(this), 99,
                            BeeTheme.border(this), 1));
                    edit.setTextColor(hasFocus ? Color.BLACK : accent2);
                });
                edit.setOnClickListener(v -> {
                    Intent intent = new Intent(this, BeeSectionActivity.class);
                    intent.putExtra("mode", "editlist");
                    intent.putExtra("sourceId", source.id);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
                    startActivity(intent);
                    overridePendingTransition(0, 0);
                });
                LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                editLp.rightMargin = dp(8);
                row.addView(edit, editLp);
                Button remove = new Button(this);
                remove.setText("Remover");
                remove.setTextSize(12.5f);
                remove.setTypeface(Typeface.DEFAULT_BOLD);
                remove.setAllCaps(false);
                remove.setTextColor(Color.parseColor("#FF8A8A"));
                remove.setFocusable(true);
                remove.setPadding(dp(14), dp(7), dp(14), dp(7));
                remove.setBackground(rounded(Color.parseColor("#241414"), 99,
                    Color.parseColor("#5A2A2A"), 1));
                remove.setOnFocusChangeListener((v, hasFocus) -> {
                    remove.setBackground(hasFocus
                        ? rounded(Color.parseColor("#EF4444"), 99, BeeTheme.text(this), 2)
                        : rounded(Color.parseColor("#241414"), 99,
                            Color.parseColor("#5A2A2A"), 1));
                    remove.setTextColor(hasFocus ? Color.WHITE
                        : Color.parseColor("#FF8A8A"));
                });
                remove.setOnClickListener(v -> {
                    BeeNativeStore.removeSource(this, source.id);
                    Toast.makeText(this, "Conta removida deste aparelho.",
                        Toast.LENGTH_SHORT).show();
                    render();
                });
                row.addView(remove);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                rowLp.topMargin = dp(10);
                row.setLayoutParams(rowLp);
                left.addView(row);
            }
            if (sources.size() > 4) {
                TextView more = text("+ " + (sources.size() - 4)
                    + " contas juntadas no mesmo catálogo",
                    BeeTheme.muted(this), 13, false);
                more.setPadding(0, dp(10), 0, 0);
                left.addView(more);
            }
        }
        View spacer = new View(this);
        left.addView(spacer, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        left.addView(actionButton("Atualizar conteúdo agora", true,
            v -> refreshContent()));
        left.addView(actionButton("Perfis locais", false,
            v -> openMode("profiles", null)));
        body.addView(left, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1.25f));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.addView(text("ADICIONAR CONTA", accent, 15, true));
        TextView note = text("Junta quantas listas/contas quiser: aparece tudo "
            + "junto e o repetido fica uma vez só, na melhor cópia.",
            BeeTheme.muted(this), 13, false);
        note.setPadding(0, dp(8), 0, dp(10));
        right.addView(note);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        grid.setRowCount(2);
        addTile(grid, tile("+", "Xtream Codes", "servidor, usuário e senha",
            v -> openMode("xtream", "Xtream Codes")), 0, 0, 1, 1);
        addTile(grid, tile("+", "EZServer", "servidor, usuário e senha",
            v -> openMode("xtream", "EZServer")), 0, 1, 1, 1);
        addTile(grid, tile("+", "FastoCloud", "servidor, usuário e senha",
            v -> openMode("xtream", "FastoCloud")), 1, 0, 1, 1);
        addTile(grid, tile("+", "M3U", "link da lista",
            v -> openMode("m3u", null)), 1, 1, 1, 1);
        right.addView(grid, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        body.addView(right, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        statusView.setText("Perfil: " + BeeNativeStore.currentProfile(this));
        return body;
    }

    private String mask(String value) {
        return value.length() <= 2 ? "***" : value.substring(0, 2) + "***";
    }

    private String typeLabel(String type) {
        if (type == null) return "Painel";
        String t = type.toLowerCase(Locale.ROOT);
        if (t.contains("m3u")) return "Lista M3U";
        if (t.contains("ez")) return "EZServer";
        if (t.contains("fasto")) return "FastoCloud";
        return "Xtream";
    }

    /** Tela de carregando em tela cheia enquanto a lista sincroniza. */
    private void showSyncLoading(String title) {
        hideSyncLoading();
        loadingOverlay = new FrameLayout(this);
        loadingOverlay.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{BeeTheme.bgTop(this), BeeTheme.bgBottom(this)}));
        loadingOverlay.setFocusable(true);
        loadingOverlay.setClickable(true);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setClipToOutline(true);
        logo.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                outline.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        try (java.io.InputStream in = getAssets().open("public/logo.png")) {
            logo.setImageBitmap(BitmapFactory.decodeStream(in));
        } catch (Exception ignored) {}
        logo.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(4));
        LinearLayout.LayoutParams logoLp =
            new LinearLayout.LayoutParams(dp(128), dp(128));
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        panel.addView(logo, logoLp);

        TextView brand = text("BUMBLEE BEE TV", BeeTheme.text(this), 15, true);
        brand.setLetterSpacing(0.18f);
        brand.setGravity(Gravity.CENTER);
        brand.setPadding(0, dp(18), 0, 0);
        panel.addView(brand, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView titleView = text(title, BeeTheme.text(this), 30, true);
        titleView.setGravity(Gravity.CENTER);
        titleView.setPadding(0, dp(10), 0, 0);
        panel.addView(titleView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));

        loadingStep = text("Conectando no painel…", accent2, 17, true);
        loadingStep.setGravity(Gravity.CENTER);
        loadingStep.setPadding(0, dp(12), 0, 0);
        panel.addView(loadingStep, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));

        ProgressBar bar = new ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        if (bar.getIndeterminateDrawable() != null) {
            bar.getIndeterminateDrawable().setColorFilter(accent,
                android.graphics.PorterDuff.Mode.SRC_IN);
        }
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(460), dp(12));
        barLp.setMargins(0, dp(26), 0, 0);
        panel.addView(bar, barLp);

        TextView hint = text("Não fecha o app. Na primeira vez pode levar um minutinho, "
            + "depois abre direto do que já tá salvo.",
            BeeTheme.muted(this), 14, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(18), 0, 0);
        panel.addView(hint, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        panel.setPadding(dp(80), 0, dp(80), 0);
        loadingOverlay.addView(panel, panelLp);
        ((ViewGroup) getWindow().getDecorView()).addView(loadingOverlay,
            new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        loadingOverlay.requestFocus();
    }

    private void hideSyncLoading() {
        if (loadingOverlay != null && loadingOverlay.getParent() instanceof ViewGroup) {
            ((ViewGroup) loadingOverlay.getParent()).removeView(loadingOverlay);
        }
        loadingOverlay = null;
        loadingStep = null;
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        // Sincronizando: controle espera, pra nao sair no meio da lista.
        if (loadingOverlay != null
                && event.getKeyCode() != android.view.KeyEvent.KEYCODE_VOLUME_UP
                && event.getKeyCode() != android.view.KeyEvent.KEYCODE_VOLUME_DOWN
                && event.getKeyCode() != android.view.KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN
                    && event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) {
                Toast.makeText(this, "Espera terminar de sincronizar…",
                    Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private BeeNativeSync.Progress syncProgress(boolean finishOnOk) {
        return new BeeNativeSync.Progress() {
            @Override public void onProgress(String message) {
                handler.post(() -> {
                    statusView.setText(message);
                    if (loadingStep != null) loadingStep.setText(message);
                });
            }

            @Override public void onDone(boolean ok, String message,
                                         int live, int movies, int series) {
                handler.post(() -> {
                    syncing = false;
                    statusView.setText(message);
                    if (ok) {
                        if (loadingStep != null) {
                            loadingStep.setText("Pronto! " + live + " canais • "
                                + movies + " filmes • " + series + " séries");
                        }
                        handler.postDelayed(() -> {
                            hideSyncLoading();
                            if (finishOnOk) {
                                // Terminou de adicionar: volta pra home carregada.
                                Intent home = new Intent(BeeSectionActivity.this,
                                    BeeHomeActivity.class);
                                home.putExtra("profileChosen", true);
                                home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                                startActivity(home);
                                overridePendingTransition(0, 0);
                                finish();
                            } else {
                                render();
                            }
                        }, 1100);
                    } else {
                        hideSyncLoading();
                        Toast.makeText(BeeSectionActivity.this, message,
                            Toast.LENGTH_LONG).show();
                    }
                });
            }
        };
    }

    private void refreshContent() {
        if (syncing) return;
        if (BeeNativeStore.sources(this).isEmpty()) {
            Toast.makeText(this, "Adiciona uma conta primeiro, do lado direito.",
                Toast.LENGTH_LONG).show();
            return;
        }
        syncing = true;
        statusView.setText("Atualizando conteúdo…");
        showSyncLoading("Atualizando teu conteúdo");
        BeeNativeSync.refreshAll(this, syncProgress(false));
    }

    private View buildXtreamLogin() {
        LinearLayout outer = centerPanel(640);
        LinearLayout panel = panelOf(outer);
        TextView note = text("Servidor pode ser só host:porta, do jeito que o "
            + "painel te passou. Usuário e senha ficam só neste aparelho.",
            Color.parseColor("#BBBBBB"), 14, false);
        note.setPadding(0, 0, 0, dp(14));
        panel.addView(note);
        EditText server = field("Servidor (ex.: painel.com:8080)", false);
        EditText username = field("Usuário", false);
        EditText password = field("Senha", true);
        panel.addView(server);
        panel.addView(username);
        panel.addView(password);
        panel.addView(actionButton("Entrar e sincronizar", true, v -> {
            String s = server.getText().toString().trim();
            String u = username.getText().toString().trim();
            String p = password.getText().toString().trim();
            if (s.isEmpty() || u.isEmpty() || p.isEmpty()) {
                Toast.makeText(this, "Preenche servidor, usuário e senha.",
                    Toast.LENGTH_LONG).show();
                return;
            }
            if (syncing) return;
            syncing = true;
            statusView.setText("Conectando no painel…");
            showSyncLoading("Sincronizando tua lista");
            BeeNativeSync.addXtream(this, s, u, p, syncProgress(true));
        }));
        return outer;
    }

    private View buildM3uLogin() {
        LinearLayout outer = centerPanel(640);
        LinearLayout panel = panelOf(outer);
        TextView note = text("Cola o link completo da lista M3U/M3U8 que teu "
            + "painel te passou.", Color.parseColor("#BBBBBB"), 14, false);
        note.setPadding(0, 0, 0, dp(14));
        panel.addView(note);
        EditText url = field("Link da lista M3U", false);
        panel.addView(url);
        panel.addView(actionButton("Adicionar e sincronizar", true, v -> {
            String value = url.getText().toString().trim();
            if (value.isEmpty()) {
                Toast.makeText(this, "Cola o link da lista primeiro.",
                    Toast.LENGTH_LONG).show();
                return;
            }
            if (syncing) return;
            syncing = true;
            statusView.setText("Baixando lista M3U…");
            showSyncLoading("Sincronizando tua lista");
            BeeNativeSync.addM3u(this, value, syncProgress(true));
        }));
        return outer;
    }

    // ---------------- EDITAR LISTA ----------------
    private View buildEditList() {
        String sourceId = getIntent().getStringExtra("sourceId");
        BeeNativeStore.Source found = null;
        for (BeeNativeStore.Source source : BeeNativeStore.sources(this)) {
            if (source.id.equals(sourceId)) { found = source; break; }
        }
        LinearLayout outer = centerPanel(920);
        LinearLayout panel = panelOf(outer);
        if (found == null) {
            panel.addView(text("Essa lista não existe mais neste aparelho.",
                Color.parseColor("#BBBBBB"), 15, false));
            return outer;
        }
        final BeeNativeStore.Source source = found;
        boolean isM3u = source.type != null
            && source.type.toLowerCase(Locale.ROOT).contains("m3u");
        TextView note = text("Nome da lista e dados do painel. "
            + "Senha em branco mantém a atual.",
            BeeTheme.muted(this), 13.5f, false);
        note.setPadding(0, 0, 0, dp(12));
        panel.addView(note);
        EditText name = field("Nome da lista (ex.: Lista principal)", false);
        name.setText(source.label != null ? source.label : "");
        EditText url = field(isM3u ? "Link da lista M3U" : "Servidor (ex.: painel.com:8080)",
            false);
        url.setText(source.url != null ? source.url : "");
        EditText username = field("Usuário", false);
        username.setText(source.username != null ? source.username : "");
        EditText password = field("Senha nova (em branco mantém a atual)", true);

        if (isM3u) {
            panel.addView(name);
            panel.addView(url);
        } else {
            LinearLayout cols = new LinearLayout(this);
            cols.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout colLeft = new LinearLayout(this);
            colLeft.setOrientation(LinearLayout.VERTICAL);
            colLeft.setPadding(0, 0, dp(7), 0);
            colLeft.addView(name);
            colLeft.addView(url);
            LinearLayout colRight = new LinearLayout(this);
            colRight.setOrientation(LinearLayout.VERTICAL);
            colRight.setPadding(dp(7), 0, 0, 0);
            colRight.addView(username);
            colRight.addView(password);
            cols.addView(colLeft, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            cols.addView(colRight, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            panel.addView(cols);
        }

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button save = actionButton("Salvar", true, v -> {
            boolean ok = BeeNativeStore.updateSource(this, source.id,
                name.getText().toString(), url.getText().toString(),
                isM3u ? source.username : username.getText().toString(),
                isM3u ? "" : password.getText().toString());
            Toast.makeText(this, ok ? "Lista salva."
                : "Não consegui salvar essa lista.", Toast.LENGTH_SHORT).show();
            if (ok) {
                mode = "account";
                recreateWithMode();
            }
        });
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        saveLp.rightMargin = dp(7);
        saveLp.bottomMargin = 0;
        save.setLayoutParams(saveLp);
        buttons.addView(save);
        Button saveSync = actionButton("Salvar e atualizar conteúdo", false, v -> {
            boolean ok = BeeNativeStore.updateSource(this, source.id,
                name.getText().toString(), url.getText().toString(),
                isM3u ? source.username : username.getText().toString(),
                isM3u ? "" : password.getText().toString());
            if (!ok) {
                Toast.makeText(this, "Não consegui salvar essa lista.",
                    Toast.LENGTH_SHORT).show();
                return;
            }
            mode = "account";
            setContentView(buildLayout());
            render();
            refreshContent();
        });
        LinearLayout.LayoutParams syncLp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        syncLp.leftMargin = dp(7);
        syncLp.bottomMargin = 0;
        saveSync.setLayoutParams(syncLp);
        buttons.addView(saveSync);
        panel.addView(buttons);
        return outer;
    }

    // ---------------- PERFIS ----------------
    private View buildProfiles() {
        LinearLayout outer = centerPanel(680);
        LinearLayout panel = panelOf(outer);
        panel.addView(text("Máximo 4 perfis, cada um com avatar, favoritos e histórico. "
            + "O conteúdo das contas é o mesmo pra todos.",
            Color.parseColor("#BBBBBB"), 14, false));
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(0, dp(16), 0, dp(6));
        String current = BeeNativeStore.currentProfile(this);
        for (String profile : BeeNativeStore.profiles(this)) {
            boolean selected = profile.equals(current);
            Button chip = new Button(this);
            chip.setText(profile + ("crianca".equals(BeeNativeStore.profileType(this, profile)) ? "  ·  criança" : "  ·  adulto") + (selected ? "  ✓" : ""));
            chip.setTextSize(15);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setAllCaps(false);
            chip.setFocusable(true);
            chip.setPadding(dp(20), dp(10), dp(20), dp(10));
            chip.setBackground(selected ? accentGradient(99)
                : rounded(BeeTheme.surface(this), 99,
                    BeeTheme.border(this), 1));
            chip.setTextColor(selected ? Color.BLACK : BeeTheme.text(this));
            chip.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus && !selected) {
                    chip.setBackground(rounded(Color.parseColor("#262626"), 99, accent, 2));
                } else if (!selected) {
                    chip.setBackground(rounded(BeeTheme.surface(this), 99,
                        BeeTheme.border(this), 1));
                }
            });
            chip.setOnClickListener(v -> {
                BeeNativeStore.switchProfile(this, profile);
                Toast.makeText(this, "Perfil " + profile + " ativo.",
                    Toast.LENGTH_SHORT).show();
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(10);
            chip.setLayoutParams(lp);
            chips.addView(chip);
        }
        panel.addView(chips);
        EditText name = field("Nome do novo perfil", false);
        panel.addView(name);
        panel.addView(actionButton("Quem está assistindo? (tela de perfis)", false, v -> {
            startActivity(new Intent(this, BeeProfileActivity.class));
            overridePendingTransition(0, 0);
        }));
        panel.addView(actionButton("Adicionar perfil", true, v -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty()) {
                Toast.makeText(this, "Escreve o nome do perfil.",
                    Toast.LENGTH_LONG).show();
                return;
            }
            if (!BeeNativeStore.addProfile(this, value)) {
                Toast.makeText(this, "Máximo de 4 perfis.", Toast.LENGTH_LONG).show();
                return;
            }
            render();
        }));
        return outer;
    }

    // ---------------- TEMAS ----------------
    private View buildThemes() {
        statusView.setText("Tema do perfil "
            + BeeNativeStore.currentProfile(this)
            + " — cada perfil tem o seu.");
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        grid.setRowCount(2);
        int index = 0;
        for (String[] theme : BeeTheme.THEMES) {
            boolean selected = theme[0].equals(BeeTheme.id(this));
            LinearLayout tile = tile("●", theme[1] + (selected ? "  ✓" : ""),
                theme[4], v -> {
                    BeeTheme.save(this, theme[0]);
                    Toast.makeText(this, "Tema " + theme[1] + " do perfil "
                        + BeeNativeStore.currentProfile(this)
                        + " — os outros perfis mantêm o deles.",
                        Toast.LENGTH_SHORT).show();
                    Intent intent = new Intent(this, BeeHomeActivity.class);
                    intent.putExtra("profileChosen", true);
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                    startActivity(intent);
                    overridePendingTransition(0, 0);
                    finish();
                });
            // Cada cartao mostra a propria cor sempre: Bumblebee e amarelo
            // mesmo com outro tema ativo.
            TextView dot = (TextView) tile.getChildAt(0);
            int ownAccent = Color.parseColor(theme[2]);
            int ownAccent2 = Color.parseColor(theme[3]);
            dot.setTextColor(ownAccent);
            GradientDrawable ownGradient = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{ownAccent2, ownAccent});
            ownGradient.setCornerRadius(dp(16));
            TextView tileLabel = (TextView) tile.getChildAt(1);
            TextView tileValue = (TextView) tile.getChildAt(2);
            GradientDrawable selectedBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{BeeTheme.shade(ownAccent, 52),
                    BeeTheme.shade(ownAccent, 30)});
            selectedBg.setCornerRadius(dp(16));
            selectedBg.setStroke(dp(2), ownAccent);
            tile.setOnFocusChangeListener((v, hasFocus) -> {
                GradientDrawable focusBg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{ownAccent2, ownAccent});
                focusBg.setCornerRadius(dp(16));
                focusBg.setStroke(dp(3), Color.WHITE);
                tile.setBackground(hasFocus ? focusBg
                    : selected ? selectedBg
                    : rounded(BeeTheme.surface(this), 16,
                        BeeTheme.border(this), 1));
                tile.setScaleX(hasFocus ? 1.02f : 1f);
                tile.setScaleY(hasFocus ? 1.02f : 1f);
                dot.setTextColor(hasFocus ? Color.BLACK : ownAccent);
                tileLabel.setTextColor(hasFocus ? Color.BLACK : BeeTheme.text(this));
                tileValue.setTextColor(hasFocus
                    ? (BeeTheme.isLight(this) ? Color.parseColor("#D9D9D9")
                        : Color.parseColor("#333333"))
                    : BeeTheme.muted(this));
            });
            if (selected) {
                tile.setBackground(selectedBg);
                dot.setTextColor(ownAccent);
                tileLabel.setTextColor(BeeTheme.text(this));
                tileValue.setTextColor(BeeTheme.muted(this));
            }
            if (selected) tile.setTag("bee-selected-theme");
            addTile(grid, tile, index / 4, index % 4, 1, 1);
            index++;
        }
        statusView.setText("Muda na hora: home, catálogo, guia e player.");
        return grid;
    }

    // ---------------- BUSCAR ----------------
    private View buildSearch() {
        LinearLayout outer = centerPanel(680);
        LinearLayout panel = panelOf(outer);
        EditText queryInput = field("Nome do canal, filme ou série…", false);
        panel.addView(queryInput);
        queryInput.post(queryInput::requestFocus);
        panel.addView(actionButton("Buscar em tudo", false, v -> {
            String value = queryInput.getText().toString().trim();
            Intent intent = new Intent(this, BeeCatalogActivity.class);
            intent.putExtra("tab", "search");
            intent.putExtra("title", "BUSCAR");
            intent.putExtra("query", value);
            intent.putExtra("accent", BeeTheme.accentHex(this));
            intent.putExtra("accent2", BeeTheme.accent2Hex(this));
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(intent);
            overridePendingTransition(0, 0);
        }));
        panel.addView(actionButton("Favoritos", false, v -> openCatalog("favorites")));
        panel.addView(actionButton("Histórico", false, v -> openCatalog("history")));
        return outer;
    }

    private void openCatalog(String tab) {
        Intent intent = new Intent(this, BeeCatalogActivity.class);
        intent.putExtra("tab", tab);
        intent.putExtra("title", "favorites".equals(tab) ? "FAVORITOS" : "HISTÓRICO");
        intent.putExtra("accent", BeeTheme.accentHex(this));
        intent.putExtra("accent2", BeeTheme.accent2Hex(this));
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        overridePendingTransition(0, 0);
    }

    // ---------------- CONFIG (sem adicionar conta aqui) ----------------
    private View buildSettings() {
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        grid.setRowCount(3);
        String playerMode = prefs().getString("playerMode", "native");
        String buffer = prefs().getString("buffer", "normal");
        boolean autoplay = prefs().getBoolean("autoplayNext", true);
        boolean sound = prefs().getBoolean("startupSound", true);

        addTile(grid, tile("▶", "Player",
            "vlc".equals(playerMode) ? "Motor VLC" : "Nativo em tela cheia",
            v -> {
                prefs().edit().putString("playerMode",
                    "vlc".equals(playerMode) ? "native" : "vlc").apply();
                render();
            }), 0, 0, 1, 1);
        addTile(grid, tile("◔", "Buffer",
            "low".equals(buffer) ? "Baixo (troca rápida)"
                : "high".equals(buffer) ? "Alto (menos travar)" : "Normal",
            v -> {
                String next = "low".equals(buffer) ? "normal"
                    : "normal".equals(buffer) ? "high" : "low";
                prefs().edit().putString("buffer", next).apply();
                render();
            }), 0, 1, 1, 1);
        addTile(grid, tile("⏭", "Reprodução automática",
            autoplay ? "Próximo episódio sozinho" : "Desligada",
            v -> {
                prefs().edit().putBoolean("autoplayNext", !autoplay).apply();
                render();
            }), 0, 2, 1, 1);
        addTile(grid, tile("♪", "Som de abertura",
            sound ? "Ligado" : "Desligado",
            v -> {
                prefs().edit().putBoolean("startupSound", !sound).apply();
                render();
            }), 0, 3, 1, 1);

        addTile(grid, tile("↻", "Atualizar conteúdo", "canais, filmes, séries e guia",
            v -> refreshContent()), 1, 0, 1, 1);
        addTile(grid, tile("✕", "Limpar cache", "baixa catálogo e guia de novo",
            v -> {
                BeeNativeStore.clearCache(this);
                Toast.makeText(this,
                    "Cache limpo. Atualiza o conteúdo pra baixar de novo.",
                    Toast.LENGTH_LONG).show();
            }), 1, 1, 1, 1);
        addTile(grid, tile("✕", "Limpar histórico", "continuar assistindo zera",
            v -> {
                BeeNativeStore.clearHistory(this);
                Toast.makeText(this, "Histórico limpo.", Toast.LENGTH_SHORT).show();
            }), 1, 2, 1, 1);
        addTile(grid, tile("✕", "Limpar favoritos", "estrela sai de tudo",
            v -> {
                BeeNativeStore.clearFavorites(this);
                Toast.makeText(this, "Favoritos limpos.", Toast.LENGTH_SHORT).show();
            }), 1, 3, 1, 1);

        addTile(grid, tile("⚠", "Limpar dados",
            confirmClearData ? "Toca de novo pra confirmar" : "apaga contas deste aparelho",
            v -> {
                if (!confirmClearData) {
                    confirmClearData = true;
                    render();
                    return;
                }
                BeeNativeStore.clearAllData(this);
                Toast.makeText(this,
                    "Dados apagados. Adiciona tua conta no botão CONTA.",
                    Toast.LENGTH_LONG).show();
                finish();
                overridePendingTransition(0, 0);
            }), 2, 0, 1, 1);
        addTile(grid, tile("▦", "App clássico", "reserva, só se precisar",
            v -> {
                Intent intent = new Intent(this, MainActivity.class);
                intent.putExtra("classic", true);
                startActivity(intent);
            }), 2, 1, 1, 1);
        addTile(grid, tile("⇪", "Atualizar pelo Wi-Fi", "envia o APK novo do celular",
            v -> openMode("wifi", null)), 2, 2, 1, 1);
        addTile(grid, tile("B", "BUMBLEE BEE TV", appVersionLabel(),
            v -> Toast.makeText(this,
                "Qualidade, imagem, som e legendas ficam dentro do player.",
                Toast.LENGTH_LONG).show()), 2, 3, 1, 1);
        statusView.setText("Adicionar conta fica no botão CONTA da home.");
        return grid;
    }
}
