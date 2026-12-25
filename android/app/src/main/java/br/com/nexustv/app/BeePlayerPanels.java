package br.com.nexustv.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Paineis do player iguais aos das fotos do Fernando: Qualidade,
 * Formato, Melhorar imagem, Som/equalizador, Legendas e Transmitir.
 * O desenho e compartilhado pelos dois motores; quem executa e a
 * Activity (ExoPlayer ou VLC) pela interface Host.
 */
public class BeePlayerPanels {
    public interface Host {
        String qualityTitle();
        String qualityBody();
        String[] copiesLabels(); // null ou 1 = sem escolha
        int currentCopy();
        void switchCopy(int index);
        String imagePreset();
        int[] imageValues(); // brilho, contraste, cor, nitidez
        void applyImage(String preset, int brightness, int contrast,
                        int saturation, int sharpness);
        String[] aspectOptions();
        int aspectIndex();
        void setAspectIndex(int index);
        void pickAudioTrack();
        String eqPreset();
        double[] eqBands();
        int[] eqExtras(); // grave, ambiente, loudness
        void applyEq(String preset, double[] bands, int bass, int surround, int loudness);
        List<String> subtitleOptions();
        int subtitleSelected();
        void selectSubtitle(int index);
        void pickSubtitleFile();
        void loadSubtitleUrl(String url);
        void autoSubtitle();
        void openExternalPlayer();
        void castScreen();
        void copyStreamLink();
    }

    private final int accent;
    private final int accent2;
    static final int TEXT = Color.WHITE;
    static final int MUTED = 0xFFBBBBBB;
    static final int LINE = 0xFF333333;

    private final Context context;
    private final Host host;

    public BeePlayerPanels(Context context, Host host, int accent, int accent2) {
        this.context = context;
        this.host = host;
        this.accent = accent;
        this.accent2 = accent2;
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, float radius, int stroke, int strokeW) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp((int) radius));
        if (strokeW > 0) d.setStroke(dp(strokeW), stroke);
        return d;
    }

    private GradientDrawable yellow(float radius) {
        GradientDrawable d = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, new int[]{accent, BeeTheme.blend(accent, 0.28)});
        d.setCornerRadius(dp((int) radius));
        return d;
    }

    private TextView text(String value, int color, float size, boolean bold) {
        TextView v = new TextView(context);
        v.setText(value);
        v.setTextColor(color);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLineSpacing(0, 1.18f);
        return v;
    }

    private View divider() {
        View v = new View(context);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.setMargins(0, dp(16), 0, dp(16));
        v.setLayoutParams(lp);
        return v;
    }

    private Button chip(String label, boolean selected, View.OnClickListener click) {
        Button b = new Button(context);
        b.setText(label);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setFocusable(true);
        b.setPadding(dp(18), dp(9), dp(18), dp(9));
        styleChip(b, selected);
        b.setOnFocusChangeListener((v, hasFocus) -> {
            boolean sel = Boolean.TRUE.equals(b.getTag());
            if (hasFocus) {
                GradientDrawable d = sel ? yellow(99) : rounded(0xFF262626, 99, accent, 2);
                if (sel) d.setStroke(dp(2), Color.WHITE);
                b.setBackground(d);
            } else {
                styleChip(b, sel);
            }
        });
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(9), dp(9));
        b.setLayoutParams(lp);
        return b;
    }

    private void styleChip(Button b, boolean selected) {
        b.setTag(selected);
        b.setBackground(selected ? yellow(99) : rounded(0xFF1E1E1E, 99, LINE, 1));
        b.setTextColor(selected ? Color.BLACK : TEXT);
    }

    private LinearLayout chipRow(List<Button> chips) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        for (Button chip : chips) row.addView(chip);
        return row;
    }

    private interface SliderListener { void onValue(int value); }

    private LinearLayout sliderRow(String label, int min, int max, int value,
                                   String suffix, SliderListener listener,
                                   SeekBar[] seekOut, TextView[] valueOut) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(10), 0, 0);
        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView name = text(label, TEXT, 15, false);
        top.addView(name, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = text(value + suffix, accent2, 15, true);
        top.addView(val);
        box.addView(top);
        SeekBar bar = new SeekBar(context);
        bar.setMax(max - min);
        bar.setProgress(value - min);
        bar.setFocusable(true);
        bar.setPadding(dp(8), dp(10), dp(8), dp(10));
        styleSeek(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                int v = min + progress;
                val.setText(v + suffix);
                if (fromUser) listener.onValue(v);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        box.addView(bar);
        if (seekOut != null) seekOut[0] = bar;
        if (valueOut != null) valueOut[0] = val;
        return box;
    }

    private void styleSeek(SeekBar bar) {
        GradientDrawable track = new GradientDrawable();
        track.setColor(0x59FFFFFF);
        track.setCornerRadius(dp(99));
        track.setSize(0, dp(5));
        GradientDrawable fill = new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT, new int[]{accent, BeeTheme.blend(accent, 0.28)});
        fill.setCornerRadius(dp(99));
        fill.setSize(0, dp(5));
        android.graphics.drawable.ClipDrawable progress =
            new android.graphics.drawable.ClipDrawable(
                fill, Gravity.LEFT, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable layers =
            new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{track, progress});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        bar.setProgressDrawable(layers);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(accent);
        thumb.setStroke(dp(2), Color.WHITE);
        thumb.setSize(dp(19), dp(19));
        bar.setThumb(thumb);
        bar.setSplitTrack(false);
    }

    private LinearLayout optionRow(String title, String desc, boolean selected,
                                   View.OnClickListener click) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(16), dp(7), dp(16), dp(7));
        row.setFocusable(true);
        row.setClickable(true);
        TextView t = text(title, selected ? Color.BLACK : TEXT, 15f, true);
        row.addView(t);
        TextView d = null;
        if (desc != null && !desc.isEmpty()) {
            d = text(desc, selected ? Color.parseColor("#333333") : MUTED, 12.5f, false);
            d.setMaxLines(1);
            d.setEllipsize(android.text.TextUtils.TruncateAt.END);
            d.setPadding(0, dp(3), 0, 0);
            row.addView(d);
        }
        TextView descView = d;
        Runnable applyStyle = () -> {
            boolean sel = Boolean.TRUE.equals(row.getTag());
            row.setBackground(sel ? yellow(14)
                : rounded(Color.TRANSPARENT, 14, Color.TRANSPARENT, 0));
            t.setTextColor(sel ? Color.BLACK : TEXT);
            if (descView != null) {
                descView.setTextColor(sel ? Color.parseColor("#333333") : MUTED);
            }
        };
        row.setTag(selected);
        applyStyle.run();
        row.setOnFocusChangeListener((v, hasFocus) -> {
            boolean sel = Boolean.TRUE.equals(row.getTag());
            if (hasFocus && !sel) {
                row.setBackground(rounded(0xFF262626, 14, accent, 2));
            } else {
                applyStyle.run();
            }
        });
        row.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(3);
        row.setLayoutParams(lp);
        return row;
    }

    private void selectOnly(List<LinearLayout> rows, LinearLayout chosen) {
        for (LinearLayout row : rows) {
            row.setTag(row == chosen);
            // Reaplica estilo pelo foco: forca redesenho via clique de estado
            row.setBackground(row == chosen ? yellow(14)
                : rounded(Color.TRANSPARENT, 14, Color.TRANSPARENT, 0));
            for (int i = 0; i < row.getChildCount(); i++) {
                View child = row.getChildAt(i);
                if (child instanceof TextView) {
                    boolean first = i == 0;
                    ((TextView) child).setTextColor(row == chosen
                        ? (first ? Color.BLACK : Color.parseColor("#333333"))
                        : (first ? TEXT : MUTED));
                }
            }
        }
    }

    // ---------------- Qualidade ----------------
    public View buildQuality() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(text(host.qualityBody(), Color.parseColor("#E8E8E8"), 15, false));
        String[] copies = host.copiesLabels();
        if (copies != null && copies.length > 1) {
            box.addView(divider());
            box.addView(text("Cópia do canal", accent, 17, true));
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(8), 0, dp(2));
            for (int i = 0; i < copies.length; i++) {
                final int idx = i;
                boolean sel = idx == host.currentCopy();
                Button chip = chip((sel ? "● " : "") + copies[i], sel,
                    v -> host.switchCopy(idx));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, 0, dp(8), 0);
                row.addView(chip, lp);
            }
            box.addView(row);
            TextView chint = text("Troca na hora, sem sair do canal. "
                + "A escolha fica salva pra este canal.", MUTED, 13, false);
            chint.setPadding(0, dp(4), 0, 0);
            box.addView(chint);
        }
        box.addView(divider());
        box.addView(text("Ferramenta de imagem", accent, 17, true));
        box.addView(imagePresetChips());
        TextView hint = text("Qualidade máxima amplia o vídeo com Lanczos até a "
            + "resolução da TV e reforça detalhe — canal SD/HD fica bem menos "
            + "borrado. Nítido reforça detalhe, Suave tira ruído, Cinema dá "
            + "contraste de filme.", MUTED, 13, false);
        hint.setPadding(0, dp(6), 0, 0);
        box.addView(hint);
        return box;
    }

    private static final String[][] IMAGE_PRESETS = {
        {"original", "Original", "100", "100", "100", "0"},
        {"max", "Qualidade máxima", "102", "110", "108", "55"},
        {"vivo", "Vivo", "105", "112", "128", "35"},
        {"cinema", "Cinema", "98", "116", "90", "20"},
        {"nitido", "Nítido", "102", "108", "106", "70"},
        {"suave", "Suave", "104", "95", "94", "0"},
    };

    private LinearLayout imagePresetChips() {
        List<Button> chips = new ArrayList<>();
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(12), 0, 0);
        LinearLayout row1 = new LinearLayout(context);
        LinearLayout row2 = new LinearLayout(context);
        for (int i = 0; i < IMAGE_PRESETS.length; i++) {
            String[] preset = IMAGE_PRESETS[i];
            Button chip = chip(preset[1], preset[0].equals(host.imagePreset()), v -> {
                for (Button c : chips) styleChip(c, c == v);
                host.applyImage(preset[0],
                    Integer.parseInt(preset[2]), Integer.parseInt(preset[3]),
                    Integer.parseInt(preset[4]), Integer.parseInt(preset[5]));
            });
            chips.add(chip);
            if (i < 3) row1.addView(chip); else row2.addView(chip);
        }
        wrap.addView(row1);
        wrap.addView(row2);
        return wrap;
    }

    // ---------------- Formato ----------------
    public View buildAspect() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        String[] options = host.aspectOptions();
        List<LinearLayout> rows = new ArrayList<>();
        for (int i = 0; i < options.length; i++) {
            int index = i;
            String desc;
            switch (options[i]) {
                case "Original":
                    desc = "Proporção que veio do painel, sem cortar nem esticar"; break;
                case "Preencher tela":
                    desc = "Enche a tela toda cortando as bordas (sem distorcer)"; break;
                case "Esticar":
                    desc = "Força a tela toda; pode deixar as pessoas largas ou finas"; break;
                case "16:9":
                    desc = "Formato padrão das TVs atuais"; break;
                case "4:3":
                    desc = "Formato antigo, com barras nas laterais"; break;
                case "21:9 Cinema":
                    desc = "Tela bem larga, estilo cinema"; break;
                default:
                    desc = ""; break;
            }
            LinearLayout row = optionRow(options[i], desc, i == host.aspectIndex(), v -> {
                selectOnly(rows, (LinearLayout) v);
                host.setAspectIndex(index);
            });
            rows.add(row);
            box.addView(row);
        }
        return box;
    }

    // ---------------- Melhorar imagem ----------------
    public View buildImage() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(imagePresetChips());
        int[] values = host.imageValues();
        int[] current = values.clone();
        SeekBar[] seeks = new SeekBar[4];
        String[] labels = {"Brilho", "Contraste", "Cor", "Nitidez"};
        int[][] ranges = {{50, 150}, {50, 150}, {0, 200}, {0, 100}};
        for (int i = 0; i < 4; i++) {
            int index = i;
            SeekBar[] seekOut = new SeekBar[1];
            box.addView(sliderRow(labels[i], ranges[i][0], ranges[i][1], current[i], "",
                value -> {
                    current[index] = value;
                    host.applyImage("custom", current[0], current[1], current[2], current[3]);
                }, seekOut, null));
            seeks[i] = seekOut[0];
        }
        TextView hint = text("Os ajustes valem na hora e ficam salvos pra próxima vez.",
            MUTED, 13, false);
        hint.setPadding(0, dp(12), 0, 0);
        box.addView(hint);
        return box;
    }

    // ---------------- Som / equalizador ----------------
    private static final Object[][] EQ_PRESETS = {
        {"normal", "Normal", new double[]{0, 0, 0, 0, 0}, 0, 0, 0},
        {"cinema", "Cinema", new double[]{6, 3, 0, 2, 5}, 60, 50, 25},
        {"voz", "Voz clara", new double[]{-4, -1, 5, 6, 2}, 0, 0, 30},
        {"grave", "Grave forte", new double[]{9, 6, 1, 0, 1}, 90, 30, 20},
        {"turbo", "Volume turbinado", new double[]{2, 1, 2, 2, 2}, 30, 0, 100},
    };

    public View buildSound() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);

        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        int maxVol = audio != null ? Math.max(1,
            audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)) : 100;
        int curVol = audio != null
            ? Math.round(audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / maxVol)
            : 50;
        box.addView(sliderRow("Volume do celular/TV", 0, 100, curVol, "%", value -> {
            if (audio != null) {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                    Math.round(value * maxVol / 100f), 0);
            }
        }, null, null));

        Button audioTrack = chip("Trocar faixa de áudio", false,
            v -> host.pickAudioTrack());
        LinearLayout trackRow = new LinearLayout(context);
        trackRow.setPadding(0, dp(12), 0, 0);
        trackRow.addView(audioTrack);
        box.addView(trackRow);

        box.addView(divider());
        box.addView(text("Equalizador", accent, 17, true));

        double[] bands = host.eqBands().clone();
        int[] extras = host.eqExtras().clone();
        List<Button> chips = new ArrayList<>();
        LinearLayout chipWrap = new LinearLayout(context);
        chipWrap.setOrientation(LinearLayout.VERTICAL);
        chipWrap.setPadding(0, dp(12), 0, 0);
        LinearLayout row1 = new LinearLayout(context);
        LinearLayout row2 = new LinearLayout(context);
        SeekBar[] bandSeeks = new SeekBar[5];
        SeekBar[] extraSeeks = new SeekBar[3];
        for (int i = 0; i < EQ_PRESETS.length; i++) {
            Object[] preset = EQ_PRESETS[i];
            Button chip = chip((String) preset[1],
                ((String) preset[0]).equals(host.eqPreset()), v -> {
                    for (Button c : chips) styleChip(c, c == v);
                    double[] presetBands = ((double[]) preset[2]).clone();
                    System.arraycopy(presetBands, 0, bands, 0, 5);
                    extras[0] = (Integer) preset[3];
                    extras[1] = (Integer) preset[4];
                    extras[2] = (Integer) preset[5];
                    for (int b = 0; b < 5; b++) {
                        if (bandSeeks[b] != null) {
                            bandSeeks[b].setProgress((int) Math.round(bands[b]) + 12);
                        }
                    }
                    for (int e = 0; e < 3; e++) {
                        if (extraSeeks[e] != null) extraSeeks[e].setProgress(extras[e]);
                    }
                    host.applyEq((String) preset[0], bands.clone(),
                        extras[0], extras[1], extras[2]);
                });
            chips.add(chip);
            if (i < 3) row1.addView(chip); else row2.addView(chip);
        }
        chipWrap.addView(row1);
        chipWrap.addView(row2);
        box.addView(chipWrap);

        String[] freqs = {"60 Hz", "230 Hz", "910 Hz", "3,6 kHz", "14 kHz"};
        for (int i = 0; i < 5; i++) {
            int index = i;
            SeekBar[] seekOut = new SeekBar[1];
            box.addView(sliderRow(freqs[i], -12, 12,
                (int) Math.round(bands[i]), " dB", value -> {
                    bands[index] = value;
                    host.applyEq("manual", bands.clone(), extras[0], extras[1], extras[2]);
                }, seekOut, null));
            bandSeeks[i] = seekOut[0];
        }
        String[] extraLabels = {"Grave extra", "Som ambiente", "Volume extra (loudness)"};
        for (int i = 0; i < 3; i++) {
            int index = i;
            SeekBar[] seekOut = new SeekBar[1];
            box.addView(sliderRow(extraLabels[i], 0, 100, extras[i], "%", value -> {
                extras[index] = value;
                host.applyEq("manual", bands.clone(), extras[0], extras[1], extras[2]);
            }, seekOut, null));
            extraSeeks[i] = seekOut[0];
        }
        return box;
    }

    // ---------------- Legendas ----------------
    public View buildSubtitles() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        List<String> options = host.subtitleOptions();
        if (options.size() > 1) {
            box.addView(text("Legenda embutida neste vídeo:", MUTED, 14, false));
            List<LinearLayout> rows = new ArrayList<>();
            for (int i = 0; i < options.size(); i++) {
                int index = i;
                LinearLayout row = optionRow(options.get(i), "",
                    i == host.subtitleSelected(), v -> {
                        selectOnly(rows, (LinearLayout) v);
                        host.selectSubtitle(index);
                    });
                rows.add(row);
                box.addView(row);
            }
            box.addView(divider());
        } else {
            box.addView(text("Este vídeo não trouxe legenda embutida do painel. "
                + "Carrega um arquivo de legenda (.srt ou .vtt) do aparelho, "
                + "cola o link de uma legenda ou busca automática em português.",
                Color.parseColor("#E8E8E8"), 15, false));
        }

        Button auto = chip("Buscar legenda automática (português)", true,
            v -> host.autoSubtitle());
        LinearLayout autoRow = new LinearLayout(context);
        autoRow.setPadding(0, dp(14), 0, 0);
        autoRow.addView(auto);
        box.addView(autoRow);

        Button file = chip("Carregar legenda do aparelho (.srt/.vtt)", false,
            v -> host.pickSubtitleFile());
        LinearLayout fileRow = new LinearLayout(context);
        fileRow.addView(file);
        box.addView(fileRow);

        LinearLayout linkRow = new LinearLayout(context);
        linkRow.setOrientation(LinearLayout.HORIZONTAL);
        linkRow.setGravity(Gravity.CENTER_VERTICAL);
        linkRow.setPadding(0, dp(8), 0, 0);
        EditText link = new EditText(context);
        link.setHint("Link da legenda (.srt/.vtt)");
        link.setHintTextColor(MUTED);
        link.setTextColor(TEXT);
        link.setTextSize(14);
        link.setSingleLine(true);
        link.setBackground(rounded(0xFF1E1E1E, 12, LINE, 1));
        link.setPadding(dp(16), dp(12), dp(16), dp(12));
        linkRow.addView(link, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button search = chip("BUSCAR", true, v -> {
            String url = link.getText().toString().trim();
            if (!url.isEmpty()) host.loadSubtitleUrl(url);
        });
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.setMargins(dp(10), 0, 0, dp(9));
        search.setLayoutParams(searchLp);
        linkRow.addView(search);
        box.addView(linkRow);
        return box;
    }

    // ---------------- Transmitir ----------------
    public View buildCast() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(optionRow("Abrir no VLC / outro player",
            "Lá dentro toca no ícone de transmitir e manda pra Chromecast ou TV "
                + "da rede. Melhor caminho pra filme e série.",
            false, v -> host.openExternalPlayer()));
        box.addView(optionRow("Transmitir a tela do aparelho",
            "Abre o Smart View / Transmitir do Android e espelha o app inteiro "
                + "na TV. Bom pra canal ao vivo.",
            false, v -> host.castScreen()));
        box.addView(optionRow("Copiar link do stream",
            "Pra colar direto num player da Smart TV. Atenção: o link leva tua "
                + "conta do painel junto — não compartilha com ninguém.",
            false, v -> host.copyStreamLink()));
        return box;
    }

    public String formatDb(double value) {
        return String.format(Locale.US, "%+.0f dB", value);
    }
}
