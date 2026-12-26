package br.com.nexustv.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.List;

/**
 * "Quem está assistindo?" estilo Netflix: até 4 perfis com avatar,
 * cada um com favoritos e histórico próprios. Abre ao iniciar o app
 * (dá pra desligar no botão embaixo) e ao trocar de perfil.
 */
public class BeeProfileActivity extends Activity {
    private int accent;
    private String appliedTheme;
    private int accent2;
    private FrameLayout root;
    private FrameLayout overlay;

    private android.media.MediaPlayer startupPlayer;

    private void playStartupSound() {
        boolean enabled = getSharedPreferences("bee-native", MODE_PRIVATE)
            .getBoolean("startupSound", true);
        if (!enabled) return;
        try {
            startupPlayer = android.media.MediaPlayer.create(this, R.raw.bee_start);
            if (startupPlayer == null) return;
            startupPlayer.setVolume(0.55f, 0.55f);
            startupPlayer.setOnCompletionListener(mp -> {
                try { mp.release(); } catch (Exception ignored) {}
                if (startupPlayer == mp) startupPlayer = null;
            });
            startupPlayer.start();
        } catch (Exception ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (appliedTheme != null && !appliedTheme.equals(BeeTheme.id(this))) {
            recreate();
            overridePendingTransition(0, 0);
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BeeCatalogActivity.preload(this);
        accent = BeeTheme.accent(this);
        accent2 = BeeTheme.accent2(this);
        appliedTheme = BeeTheme.id(this);
        setContentView(buildLayout());
        if (savedInstanceState == null) {
            playStartupSound();
            BeeSplash.show(this, accent, accent2,
                new android.os.Handler(android.os.Looper.getMainLooper()));
        }
    }

    private TextView text(String value, int color, float size, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(color);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private GradientDrawable rounded(int color, float radius, int stroke, int strokeW) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (strokeW > 0) d.setStroke(dp(strokeW), stroke);
        return d;
    }

    /** Fundo premium: brilho suave do tema. */
    private class BgView extends View {
        BgView() { super(BeeProfileActivity.this); }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setShader(new RadialGradient(w * 0.5f, h * 0.46f,
                Math.min(w, h) * 0.66f,
                Color.argb(22, Color.red(accent), Color.green(accent), Color.blue(accent)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawCircle(w * 0.5f, h * 0.46f, Math.min(w, h) * 0.66f, paint);
        }
    }

    private View buildLayout() {
        root = new FrameLayout(this);
        root.setBackground(new BeeBackdrop(this));
        root.addView(new BgView(), new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(dp(40), dp(26), dp(40), dp(24));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setGravity(Gravity.CENTER);
        ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setClipToOutline(true);
        logo.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                outline.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        try (InputStream in = getAssets().open("public/logo.png")) {
            logo.setImageBitmap(BitmapFactory.decodeStream(in));
        } catch (Exception ignored) {}
        brand.addView(logo, new LinearLayout.LayoutParams(dp(68), dp(68)));
        TextView brandText = text("BUMBLEE  BEE TV", BeeTheme.text(this), 16, true);
        brandText.setLetterSpacing(0.22f);
        brandText.setPadding(dp(14), 0, 0, 0);
        brand.addView(brandText);
        column.addView(brand);

        TextView title = text("Quem está assistindo?", BeeTheme.text(this), 40, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(26), 0, 0);
        column.addView(title);

        TextView sub = text("Cada perfil tem seus favoritos e seu continuar assistindo.",
            Color.parseColor("#CBB3C2"), 15, false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(8), 0, 0);
        column.addView(sub);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        List<String> profiles = BeeNativeStore.profiles(this);
        String current = BeeNativeStore.currentProfile(this);
        View firstFocus = null;
        for (String name : profiles) {
            View card = profileCard(name, name.equals(current));
            row.addView(card);
            if (firstFocus == null || name.equals(current)) firstFocus = card;
        }
        if (profiles.size() < 4) {
            row.addView(addCard());
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        column.addView(row, rowLp);

        TextView hint = text("Segura o OK num perfil pra trocar o avatar ou excluir  •  máximo 4 perfis",
            BeeTheme.muted(this), 13.5f, false);
        hint.setGravity(Gravity.CENTER);
        column.addView(hint);

        Button askToggle = pillButton(askLabel(), v -> {
            boolean ask = getSharedPreferences("bee-native", MODE_PRIVATE)
                .getBoolean("askProfile", true);
            getSharedPreferences("bee-native", MODE_PRIVATE).edit()
                .putBoolean("askProfile", !ask).apply();
            ((Button) v).setText(askLabel());
            Toast.makeText(this, !ask
                ? "Vai perguntar o perfil ao abrir o app."
                : "Não pergunta mais: abre direto no último perfil.",
                Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toggleLp.gravity = Gravity.CENTER_HORIZONTAL;
        toggleLp.setMargins(0, dp(16), 0, 0);
        column.addView(askToggle, toggleLp);

        root.addView(column, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (firstFocus != null) {
            View target = firstFocus;
            target.post(target::requestFocus);
        }
        return root;
    }

    private String askLabel() {
        boolean ask = getSharedPreferences("bee-native", MODE_PRIVATE)
            .getBoolean("askProfile", true);
        return "Perguntar o perfil ao abrir: " + (ask ? "SIM" : "NÃO");
    }

    private Button pillButton(String label, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(13.5f);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setAllCaps(false);
        button.setTextColor(BeeTheme.text(this));
        button.setFocusable(true);
        button.setPadding(dp(22), dp(11), dp(22), dp(11));
        button.setBackground(BeeTheme.surfaceGradient(this, 99,
            getResources().getDisplayMetrics().density));
        button.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(6));
        button.setOnFocusChangeListener((v, hasFocus) -> {
            GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                BeeTheme.isLight(this) ? new int[]{0xFFFFFFFF, 0xFFF0F0F4}
                    : new int[]{BeeTheme.blend(accent, 0.10),
                        BeeTheme.blend(accent, 0.46)});
            d.setCornerRadius(dp(99));
            button.setBackground(hasFocus ? d
                : BeeTheme.surfaceGradient(this, 99,
                    getResources().getDisplayMetrics().density));
            button.setTextColor(hasFocus ? Color.BLACK : BeeTheme.text(this));
            button.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : hasFocus ? dp(14) : dp(6));
        });
        button.setOnClickListener(click);
        return button;
    }

    private View profileCard(String name, boolean isCurrent) {
        String[] avatar = BeeNativeStore.profileAvatar(this, name);
        int color = Color.parseColor(avatar[1]);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setPadding(dp(18), dp(16), dp(18), dp(14));

        BeeAvatarView disc = new BeeAvatarView(this,
            BeeNativeStore.profileAvatarIndex(this, name));
        disc.setStyle("crianca".equals(BeeNativeStore.profileType(this, name))
            ? BeeAvatarView.STYLE_KIDS : BeeAvatarView.STYLE_ADULT);
        disc.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(12));
        card.addView(disc, new LinearLayout.LayoutParams(dp(150), dp(150)));

        TextView nameView = text(name, BeeTheme.text(this), 19, true);
        nameView.setGravity(Gravity.CENTER);
        nameView.setMaxLines(1);
        nameView.setPadding(0, dp(14), 0, 0);
        card.addView(nameView);

        String[] ownTheme = BeeTheme.themeForProfile(this, name);
        TextView tag = text(isCurrent ? "ÚLTIMO USADO"
            : ownTheme[1].toUpperCase(java.util.Locale.ROOT),
            Color.parseColor(ownTheme[2]), 11, true);
        tag.setLetterSpacing(0.12f);
        tag.setMaxLines(1);
        tag.setGravity(Gravity.CENTER);
        tag.setPadding(0, dp(4), 0, 0);
        card.addView(tag);

        card.setOnFocusChangeListener((v, hasFocus) -> {
            card.setScaleX(hasFocus ? 1.09f : 1f);
            card.setScaleY(hasFocus ? 1.09f : 1f);
            disc.setRing(hasFocus, BeeTheme.isLight(this) ? accent : Color.WHITE);
            disc.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : hasFocus ? dp(22) : dp(12));
            nameView.setTextColor(hasFocus ? accent : BeeTheme.text(this));
        });
        card.setOnClickListener(v -> choose(name));
        card.setOnLongClickListener(v -> {
            showEdit(name);
            return true;
        });
        // Segurar OK no controle abre editar (onLongClick nao dispara no D-pad).
        final long[] downAt = {0};
        final boolean[] longDone = {false};
        card.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER
                    && keyCode != android.view.KeyEvent.KEYCODE_ENTER) {
                return false;
            }
            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) {
                    downAt[0] = event.getDownTime();
                    longDone[0] = false;
                } else if (!longDone[0] && (event.getEventTime() - downAt[0] > 450
                        || (event.getFlags()
                            & android.view.KeyEvent.FLAG_LONG_PRESS) != 0)) {
                    longDone[0] = true;
                    showEdit(name);
                }
                return true;
            }
            if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                if (!longDone[0]) choose(name);
                longDone[0] = false;
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            dp(196), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(14), 0, dp(14), 0);
        card.setLayoutParams(lp);
        return card;
    }

    private View addCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setPadding(dp(18), dp(16), dp(18), dp(14));

        TextView disc = new TextView(this);
        disc.setText("+");
        disc.setTextSize(58);
        disc.setTypeface(Typeface.DEFAULT_BOLD);
        disc.setTextColor(accent2);
        disc.setGravity(Gravity.CENTER);
        GradientDrawable discBg = new GradientDrawable();
        discBg.setShape(GradientDrawable.OVAL);
        discBg.setColor(Color.argb(36, Color.red(accent),
            Color.green(accent), Color.blue(accent)));
        discBg.setStroke(dp(2), BeeTheme.border(this), dp(8), dp(6));
        disc.setBackground(discBg);
        card.addView(disc, new LinearLayout.LayoutParams(dp(150), dp(150)));

        TextView nameView = text("Adicionar", Color.parseColor("#CBB3C2"), 19, true);
        nameView.setGravity(Gravity.CENTER);
        nameView.setPadding(0, dp(14), 0, 0);
        card.addView(nameView);
        TextView tag = text(" ", accent2, 11, true);
        tag.setPadding(0, dp(4), 0, 0);
        card.addView(tag);

        card.setOnFocusChangeListener((v, hasFocus) -> {
            card.setScaleX(hasFocus ? 1.09f : 1f);
            card.setScaleY(hasFocus ? 1.09f : 1f);
            disc.setTextColor(hasFocus ? BeeTheme.text(this) : accent2);
            nameView.setTextColor(hasFocus ? BeeTheme.text(this) : BeeTheme.muted(this));
        });
        card.setOnClickListener(v -> showAdd());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            dp(196), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(14), 0, dp(14), 0);
        card.setLayoutParams(lp);
        return card;
    }

    private boolean choosing = false;

    private void choose(String name) {
        if (choosing) return;
        choosing = true;
        showWelcome(name);
        long startedAt = System.currentTimeMillis();
        // Trocar de perfil le/reescreve arquivos grandes: fora da tela,
        // com o Bem-vindo segurando a transicao e a lista pre-carregando.
        new Thread(() -> {
            BeeNativeStore.switchProfile(this, name);
            BeeCatalogActivity.preload(this, () -> {
                long wait = 2600 - (System.currentTimeMillis() - startedAt);
                if (wait > 0) {
                    try { Thread.sleep(wait); } catch (Exception ignored) {}
                }
                runOnUiThread(() -> {
                    Intent home = new Intent(this, BeeHomeActivity.class);
                    home.putExtra("profileChosen", true);
                    home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                    startActivity(home);
                    overridePendingTransition(android.R.anim.fade_in,
                        android.R.anim.fade_out);
                    finish();
                });
            });
        }, "bee-switch-profile").start();
    }

    private void showWelcome(String name) {
        // Cor do perfil escolhido, nao a do perfil anterior.
        String[] theme = BeeTheme.themeForProfile(this, name);
        boolean light = "branco".equals(theme[0]);
        int wAccent = Color.parseColor(theme[2]);
        int wText = light ? 0xFF111116 : Color.WHITE;
        int wMuted = light ? 0xFF5A5A64 : 0xFFA8A8A8;
        FrameLayout welcome = new FrameLayout(this);
        welcome.setBackgroundColor(light ? 0xFFF4F4F6
            : BeeTheme.shade(wAccent, 21));
        welcome.setClickable(true);
        welcome.setFocusable(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        TextView logo = text("BUMBLEE  BEE TV", wAccent, 15, true);
        logo.setGravity(Gravity.CENTER);
        logo.setLetterSpacing(0.3f);
        box.addView(logo);
        TextView hello = text("Bem-vindo, " + name, wText, 40, true);
        hello.setSingleLine(false);
        hello.setGravity(Gravity.CENTER);
        hello.setPadding(0, dp(18), 0, 0);
        box.addView(hello);
        TextView sub = text("preparando teu conteúdo…", wMuted, 16, false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(10), 0, dp(26));
        box.addView(sub);
        android.widget.ProgressBar bar = new android.widget.ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.getIndeterminateDrawable().setColorFilter(wAccent,
            android.graphics.PorterDuff.Mode.SRC_IN);
        box.addView(bar, new LinearLayout.LayoutParams(dp(280), dp(6)));
        welcome.addView(box, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(welcome, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));
        box.setAlpha(0f);
        box.setScaleX(0.96f);
        box.setScaleY(0.96f);
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(450).start();
        welcome.requestFocus();
    }

    // ---------- Adicionar / editar perfil ----------
    private FrameLayout showPanel(LinearLayout panel) {
        hidePanel();
        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.parseColor("#B3000000"));
        overlay.setFocusable(true);
        overlay.setClickable(true);
        panel.setPadding(dp(34), dp(14), dp(34), dp(12));
        panel.setBackground(BeeTheme.surfaceGradient(this, 20,
            getResources().getDisplayMetrics().density));
        panel.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(16));
        overlay.addView(panel, new FrameLayout.LayoutParams(
            dp(800), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(overlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return overlay;
    }

    private void hidePanel() {
        if (overlay != null && overlay.getParent() instanceof ViewGroup) {
            ((ViewGroup) overlay.getParent()).removeView(overlay);
        }
        overlay = null;
    }

    /** Grade 5x2 de avatares desenhados, com nome e anel de selecao. */
    private LinearLayout avatarGrid(int[] selected, BeeAvatarView preview,
                                    TextView previewName, int style) {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setGravity(Gravity.CENTER_HORIZONTAL);
        java.util.List<BeeAvatarView> discs = new java.util.ArrayList<>();
        for (int rowIdx = 0; rowIdx < 2; rowIdx++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            for (int col = 0; col < 5; col++) {
                int index = rowIdx * 5 + col;
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setFocusable(true);
                cell.setClickable(true);
                cell.setId(9320 + index);
                cell.setNextFocusUpId(index < 5 ? 9310 : 9320 + index - 5);
                cell.setNextFocusDownId(index < 5
                    ? 9320 + index + 5 : 9340 + Math.min(col, 3));
                cell.setNextFocusLeftId(9320 + rowIdx * 5 + Math.max(0, col - 1));
                cell.setNextFocusRightId(9320 + rowIdx * 5 + Math.min(4, col + 1));
                cell.setPadding(dp(6), dp(4), dp(6), dp(2));
                BeeAvatarView disc = new BeeAvatarView(this, index);
                disc.setStyle(style);
                disc.setRing(selected[0] == index, accent);
                discs.add(disc);
                cell.addView(disc, new LinearLayout.LayoutParams(dp(44), dp(44)));
                TextView label = text(BeeAvatarView.NAMES[index],
                    selected[0] == index ? accent2 : BeeTheme.muted(this),
                    11.5f, selected[0] == index);
                label.setGravity(Gravity.CENTER);
                label.setPadding(0, dp(3), 0, 0);
                cell.addView(label);
                cell.setOnFocusChangeListener((v, hasFocus) -> {
                    cell.setScaleX(hasFocus ? 1.12f : 1f);
                    cell.setScaleY(hasFocus ? 1.12f : 1f);
                    disc.setRing(hasFocus || selected[0] == index,
                        hasFocus ? Color.WHITE : accent);
                    if (hasFocus && preview != null) {
                        preview.setAvatarIndex(index);
                        if (previewName != null) {
                            previewName.setText(BeeAvatarView.NAMES[index]);
                        }
                    }
                });
                cell.setOnClickListener(v -> {
                    selected[0] = index;
                    for (int i = 0; i < discs.size(); i++) {
                        discs.get(i).setRing(i == index, accent);
                    }
                    disc.setRing(true, Color.WHITE);
                    if (preview != null) preview.setAvatarIndex(index);
                    if (previewName != null) {
                        previewName.setText(BeeAvatarView.NAMES[index]);
                    }
                });
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                    dp(104), ViewGroup.LayoutParams.WRAP_CONTENT);
                cellLp.setMargins(dp(3), dp(2), dp(3), dp(2));
                row.addView(cell, cellLp);
            }
            grid.addView(row);
        }
        return grid;
    }

    /** Temas em 2 fileiras de 4: bolinha da cor + nome, anel no escolhido. */
    private LinearLayout themeRow(String[] selectedTheme) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        java.util.List<LinearLayout> chips = new java.util.ArrayList<>();
        java.util.List<Runnable> styles = new java.util.ArrayList<>();
        LinearLayout row = null;
        int idx = 0;
        for (String[] theme : BeeTheme.THEMES) {
            if (idx % 4 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);
                wrap.addView(row);
            }
            idx++;
            int own = Color.parseColor(theme[2]);
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setFocusable(true);
            chip.setClickable(true);
            int chipIdx = idx - 1;
            chip.setId(9340 + chipIdx);
            chip.setNextFocusUpId(chipIdx < 4 ? 9325 + chipIdx : 9340 + chipIdx - 4);
            chip.setNextFocusDownId(chipIdx < 4 ? 9340 + chipIdx + 4 : 9361);
            chip.setNextFocusLeftId(9340 + Math.max(0, chipIdx - 1));
            chip.setNextFocusRightId(9340 + Math.min(7, chipIdx + 1));
            chip.setPadding(dp(12), dp(5), dp(14), dp(5));
            TextView dot = text("●", own, 15, true);
            chip.addView(dot);
            TextView label = text(theme[1].replace(" Elétrico", "")
                .replace(" Neon", "").replace(" Esmeralda", "")
                .replace(" Cinema", "").replace(" Choque", ""), BeeTheme.text(this), 13, true);
            label.setPadding(dp(6), 0, 0, 0);
            chip.addView(label);
            Runnable style = () -> {
                boolean sel = theme[0].equals(selectedTheme[0]);
                chip.setBackground(rounded(
                    sel ? BeeTheme.shade(own, 56) : BeeTheme.surface(this),
                    99, sel ? own : BeeTheme.border(this), sel ? 2 : 1));
                label.setTextColor(sel ? BeeTheme.text(this)
                    : BeeTheme.muted(this));
            };
            styles.add(style);
            style.run();
            chip.setOnFocusChangeListener((v, hasFocus) -> {
                chip.setScaleX(hasFocus ? 1.08f : 1f);
                chip.setScaleY(hasFocus ? 1.08f : 1f);
                if (hasFocus) {
                    chip.setBackground(rounded(BeeTheme.shade(own, 72),
                        99, BeeTheme.text(this), 2));
                } else {
                    style.run();
                }
            });
            chip.setOnClickListener(v -> {
                selectedTheme[0] = theme[0];
                for (Runnable st : styles) st.run();
                chip.setBackground(rounded(BeeTheme.shade(own, 72),
                    99, BeeTheme.text(this), 2));
            });
            chips.add(chip);
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            chipLp.setMargins(dp(4), dp(3), dp(4), dp(3));
            row.addView(chip, chipLp);
        }
        return wrap;
    }

    /** Adulto ou crianca: muda o estilo dos avatares na hora. */
    private LinearLayout typeRow(String[] selectedType, Runnable onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        String[][] types = {{"adulto", "Adulto — avatares sérios"},
            {"crianca", "Criança — avatares coloridos"}};
        java.util.List<Button> buttons = new java.util.ArrayList<>();
        int typeIdx = 0;
        for (String[] type : types) {
            final int ti = typeIdx++;
            Button button = pillButton(type[1], v -> {
                selectedType[0] = type[0];
                for (Button other : buttons) {
                    other.setBackground(BeeTheme.surfaceGradient(this, 99,
                        getResources().getDisplayMetrics().density));
                    other.setTextColor(BeeTheme.text(this));
                }
                v.setBackground(rounded(BeeTheme.shade(accent, 64), 99,
                    accent, 2));
                onChange.run();
            });
            if (type[0].equals(selectedType[0])) {
                button.setBackground(rounded(BeeTheme.shade(accent, 64), 99,
                    accent, 2));
            }
            button.setId(9310 + ti);
            button.setNextFocusUpId(9300);
            button.setNextFocusDownId(ti == 0 ? 9321 : 9323);
            button.setNextFocusLeftId(9310);
            button.setNextFocusRightId(9311);
            buttons.add(button);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(5), 0, dp(5), 0);
            row.addView(button, lp);
        }
        return row;
    }

    private EditText nameField(String hint, String value) {
        EditText input = new EditText(this);
        input.setId(9300);
        input.setNextFocusDownId(9310);
        input.setHint(hint);
        input.setHintTextColor(BeeTheme.muted(this));
        input.setText(value);
        input.setTextColor(BeeTheme.text(this));
        input.setTextSize(18);
        input.setTypeface(Typeface.DEFAULT_BOLD);
        input.setSingleLine(true);
        input.setBackground(rounded(BeeTheme.fieldBg(this), 14,
            BeeTheme.border(this), 1));
        input.setPadding(dp(20), dp(13), dp(20), dp(13));
        input.setOnFocusChangeListener((v, hasFocus) ->
            input.setBackground(rounded(BeeTheme.fieldBg(this), 14,
                hasFocus ? accent : BeeTheme.border(this), hasFocus ? 2 : 1)));
        // EditText engole o DPAD_DOWN (cursor): sem isto o controle
        // ficava preso no nome e nao chegava em avatar/tema.
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        input.setOnEditorActionListener((v, actionId, event) -> {
            android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
            View next = v.getRootView().findViewById(9310);
            if (next != null) next.requestFocus();
            return true;
        });
        input.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != android.view.KeyEvent.ACTION_DOWN) {
                return false;
            }
            if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {
                View next = v.getRootView().findViewById(9310);
                if (next != null) next.requestFocus();
                return true;
            }
            return false;
        });
        return input;
    }

    /** Topo do painel: previa grande do avatar + nome do perfil. */
    private LinearLayout panelHeader(BeeAvatarView preview,
                                     TextView previewName, EditText nameInput,
                                     String titleText) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        preview.setElevation(BeeTheme.isLight(this) || BeeTheme.isBlack(this) ? 0 : dp(14));
        header.addView(preview, new LinearLayout.LayoutParams(dp(64), dp(64)));
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(dp(26), 0, 0, 0);
        TextView title = text(titleText, BeeTheme.text(this), 27, true);
        right.addView(title);
        previewName.setTextColor(accent2);
        previewName.setTextSize(14);
        previewName.setTypeface(Typeface.DEFAULT_BOLD);
        previewName.setPadding(0, dp(2), 0, dp(8));
        right.addView(previewName);
        right.addView(nameInput, new LinearLayout.LayoutParams(
            dp(400), ViewGroup.LayoutParams.WRAP_CONTENT));
        header.addView(right);
        return header;
    }

    private TextView sectionLabel(String value) {
        TextView label = text(value, accent2, 13.5f, true);
        label.setLetterSpacing(0.14f);
        label.setPadding(0, dp(6), 0, dp(3));
        return label;
    }

    private void showAdd() {
        if (BeeNativeStore.profiles(this).size() >= 4) {
            Toast.makeText(this, "Máximo de 4 perfis, igual tu pediu.",
                Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        int[] selected = {BeeNativeStore.profiles(this).size()
            % BeeNativeStore.AVATARS.length};
        String[] selectedTheme = {BeeTheme.id(this)};
        String[] selectedType = {"adulto"};
        BeeAvatarView preview = new BeeAvatarView(this, selected[0]);
        preview.setStyle(BeeAvatarView.STYLE_ADULT);
        TextView previewName = new TextView(this);
        previewName.setText(BeeAvatarView.NAMES[selected[0]]);
        EditText nameInput = nameField("Nome do perfil", "");
        panel.addView(panelHeader(preview, previewName, nameInput,
            "Novo perfil"));

        panel.addView(sectionLabel("TIPO DE CONTA"));
        FrameLayout gridHolder = new FrameLayout(this);
        panel.addView(typeRow(selectedType, () -> {
            int style = "crianca".equals(selectedType[0])
                ? BeeAvatarView.STYLE_KIDS : BeeAvatarView.STYLE_ADULT;
            preview.setStyle(style);
            gridHolder.removeAllViews();
            gridHolder.addView(avatarGrid(selected, preview, previewName, style));
        }));
        panel.addView(sectionLabel("ESCOLHE O AVATAR"));
        gridHolder.addView(avatarGrid(selected, preview, previewName,
            BeeAvatarView.STYLE_ADULT));
        panel.addView(gridHolder);
        panel.addView(sectionLabel("COR DO TEMA DESTE PERFIL"));
        panel.addView(themeRow(selectedTheme));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, dp(8), 0, 0);
        Button cancel = pillButton("Cancelar", v -> hidePanel());
        cancel.setId(9360); cancel.setNextFocusUpId(9344); cancel.setNextFocusRightId(9361);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
            dp(190), ViewGroup.LayoutParams.WRAP_CONTENT);
        cancelLp.rightMargin = dp(14);
        actions.addView(cancel, cancelLp);
        Button create = pillButton("Criar perfil", v -> {
            String name = nameInput.getText().toString().trim();
            if (name.isEmpty()) {
                Toast.makeText(this, "Dá um nome pro perfil primeiro.",
                    Toast.LENGTH_SHORT).show();
                nameInput.requestFocus();
                return;
            }
            if (BeeNativeStore.profiles(this).contains(name)) {
                Toast.makeText(this, "Já tem um perfil com esse nome.",
                    Toast.LENGTH_SHORT).show();
                return;
            }
            if (!BeeNativeStore.addProfile(this, name)) {
                Toast.makeText(this, "Máximo de 4 perfis.", Toast.LENGTH_LONG).show();
                return;
            }
            BeeNativeStore.setProfileAvatar(this, name, selected[0]);
            BeeNativeStore.setProfileType(this, name, selectedType[0]);
            BeeTheme.saveForProfile(this, name, selectedTheme[0]);
            hidePanel();
            recreate();
            overridePendingTransition(0, 0);
            Toast.makeText(this, "Perfil " + name + " criado — "
                + BeeAvatarView.NAMES[selected[0]] + ", tema "
                + selectedTheme[0] + ".", Toast.LENGTH_SHORT).show();
        });
        create.setId(9361); create.setNextFocusUpId(9346); create.setNextFocusLeftId(9360);
        actions.addView(create, new LinearLayout.LayoutParams(
            dp(240), ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(actions);

        showPanel(panel);
        nameInput.post(nameInput::requestFocus);
    }

    private void showEdit(String name) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        int[] selected = {BeeNativeStore.profileAvatarIndex(this, name)};
        String[] selectedTheme = {BeeTheme.idForProfile(this, name)};
        String[] selectedType = {BeeNativeStore.profileType(this, name)};
        BeeAvatarView preview = new BeeAvatarView(this, selected[0]);
        preview.setStyle("crianca".equals(selectedType[0])
            ? BeeAvatarView.STYLE_KIDS : BeeAvatarView.STYLE_ADULT);
        TextView previewName = new TextView(this);
        previewName.setText(BeeAvatarView.NAMES[selected[0]]);
        EditText nameInput = nameField("Nome do perfil", name);
        panel.addView(panelHeader(preview, previewName, nameInput,
            "Editar perfil"));

        panel.addView(sectionLabel("TIPO DE CONTA"));
        FrameLayout gridHolder = new FrameLayout(this);
        panel.addView(typeRow(selectedType, () -> {
            int style = "crianca".equals(selectedType[0])
                ? BeeAvatarView.STYLE_KIDS : BeeAvatarView.STYLE_ADULT;
            preview.setStyle(style);
            gridHolder.removeAllViews();
            gridHolder.addView(avatarGrid(selected, preview, previewName, style));
        }));
        panel.addView(sectionLabel("TROCAR O AVATAR"));
        gridHolder.addView(avatarGrid(selected, preview, previewName,
            "crianca".equals(selectedType[0])
                ? BeeAvatarView.STYLE_KIDS : BeeAvatarView.STYLE_ADULT));
        panel.addView(gridHolder);
        panel.addView(sectionLabel("COR DO TEMA DESTE PERFIL"));
        panel.addView(themeRow(selectedTheme));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, dp(8), 0, 0);
        if (BeeNativeStore.profiles(this).size() > 1) {
            Button delete = pillButton("Excluir perfil", v -> {
                BeeNativeStore.deleteProfile(this, name);
                hidePanel();
                recreate();
                overridePendingTransition(0, 0);
                Toast.makeText(this, "Perfil " + name + " excluído.",
                    Toast.LENGTH_SHORT).show();
            });
            delete.setId(9360); delete.setNextFocusUpId(9344); delete.setNextFocusRightId(9361);
            LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
                dp(210), ViewGroup.LayoutParams.WRAP_CONTENT);
            delLp.rightMargin = dp(14);
            actions.addView(delete, delLp);
        }
        Button save = pillButton("Salvar", v -> {
            BeeNativeStore.setProfileAvatar(this, name, selected[0]);
            BeeNativeStore.setProfileType(this, name, selectedType[0]);
            BeeTheme.saveForProfile(this, name, selectedTheme[0]);
            hidePanel();
            recreate();
            overridePendingTransition(0, 0);
            Toast.makeText(this, "Perfil " + name + " salvo.",
                Toast.LENGTH_SHORT).show();
        });
        save.setId(9361); save.setNextFocusUpId(9346); save.setNextFocusLeftId(9360);
        actions.addView(save, new LinearLayout.LayoutParams(
            dp(240), ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(actions);

        showPanel(panel);
    }

    @Override
    public void onBackPressed() {
        if (overlay != null) {
            hidePanel();
            return;
        }
        // Voltar aqui entra no último perfil usado, sem travar a pessoa fora.
        choose(BeeNativeStore.currentProfile(this));
    }
}
