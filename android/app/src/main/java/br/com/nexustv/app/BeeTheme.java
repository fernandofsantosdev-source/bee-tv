package br.com.nexustv.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

/** Tema do app inteiro nativo: home, catalogo, guia, detalhes e player. */
public class BeeTheme {
    public static final String[][] THEMES = {
        {"bumblebee", "Bumblebee", "#FFC400", "#FFD23F", "Preto e amarelo, o original"},
        {"azul", "Azul Elétrico", "#22B8FF", "#8FDCFF", "Preto e azul, igual ao app das fotos"},
        {"roxo", "Roxo Neon", "#A855F7", "#D8B4FE", "Preto e roxo"},
        {"verde", "Verde Esmeralda", "#22C55E", "#86EFAC", "Preto e verde"},
        {"vermelho", "Vermelho Cinema", "#EF4444", "#FCA5A5", "Preto e vermelho"},
        {"rosa", "Rosa Choque", "#EC4899", "#F9A8D4", "Preto e rosa"},
        {"preto", "Preto", "#9E9E9E", "#E0E0E0", "Preto puro e grafite"},
        {"branco", "Branco", "#111116", "#55555F", "Fundo branco, texto preto"},
    };

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("bee-native", Context.MODE_PRIVATE);
    }

    private static String profileKey(String profile) {
        return profile.toLowerCase(java.util.Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-");
    }

    private static String currentProfile(Context context) {
        return prefs(context).getString("currentProfile", "Principal");
    }

    /** Tema do perfil atual. Quem nunca trocou herda o tema geral;
     *  ao trocar, fica salvo só pra ele. */
    public static String id(Context context) {
        return idForProfile(context, currentProfile(context));
    }

    public static String idForProfile(Context context, String profile) {
        String own = prefs(context).getString("theme-" + profileKey(profile), null);
        if (own != null) return own;
        return prefs(context).getString("theme", "bumblebee");
    }

    public static String[] themeForProfile(Context context, String profile) {
        String id = idForProfile(context, profile);
        for (String[] theme : THEMES) {
            if (theme[0].equals(id)) return theme;
        }
        return THEMES[0];
    }

    public static boolean hasSaved(Context context) {
        return prefs(context).contains("theme");
    }

    public static void save(Context context, String themeId) {
        prefs(context).edit()
            .putString("theme-" + profileKey(currentProfile(context)), themeId)
            .putString("theme", themeId)
            .apply();
    }

    /** Salva o tema de um perfil especifico, sem mexer nos outros. */
    public static void saveForProfile(Context context, String profile,
                                      String themeId) {
        prefs(context).edit()
            .putString("theme-" + profileKey(profile), themeId)
            .apply();
    }

    public static String[] current(Context context) {
        String id = id(context);
        for (String[] theme : THEMES) {
            if (theme[0].equals(id)) return theme;
        }
        return THEMES[0];
    }

    public static int accent(Context context) {
        return Color.parseColor(current(context)[2]);
    }

    public static int accent2(Context context) {
        return Color.parseColor(current(context)[3]);
    }

    public static String accentHex(Context context) {
        return current(context)[2];
    }

    public static String accent2Hex(Context context) {
        return current(context)[3];
    }

    /** Mistura a cor com preto: 0 = cor pura, 1 = preto. */
    public static int blend(int color, double blackRatio) {
        double keep = 1.0 - blackRatio;
        return Color.rgb(
            Math.min(255, (int) Math.round(Color.red(color) * keep)),
            Math.min(255, (int) Math.round(Color.green(color) * keep)),
            Math.min(255, (int) Math.round(Color.blue(color) * keep)));
    }

    /**
     * Escala a cor do tema ate o canal mais forte valer maxChannel.
     * E assim que todo tema fica com a mesma cara escura da previa
     * aprovada: no rosa da exatamente #220A16 (34), #150610 (21) e
     * #0D040A (13); no amarelo vira marrom bem escuro, nao oliva claro.
     */
    public static int shade(int color, int maxChannel) {
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        int max = Math.max(r, Math.max(g, b));
        if (max == 0) return Color.BLACK;
        float scale = (float) maxChannel / max;
        return Color.rgb(Math.round(r * scale), Math.round(g * scale),
            Math.round(b * scale));
    }

    public static boolean isLight(Context context) {
        return "branco".equals(id(context));
    }

    public static boolean isBlack(Context context) {
        return "preto".equals(id(context));
    }

    /** Cor principal de texto da tela (preto no tema Branco). */
    public static int text(Context context) {
        return isLight(context) ? 0xFF111116 : Color.WHITE;
    }

    public static int muted(Context context) {
        return isLight(context) ? 0xFF5A5A64 : 0xFFA8A8A8;
    }

    public static int bgTop(Context context) {
        if (isLight(context)) return 0xFFFFFFFF;
        if (isBlack(context)) return 0xFF0A0A0A;
        return shade(accent(context), 34);
    }
    public static int bgMid(Context context) {
        if (isLight(context)) return 0xFFF4F4F7;
        if (isBlack(context)) return 0xFF050505;
        return shade(accent(context), 21);
    }
    public static int bgBottom(Context context) {
        if (isLight(context)) return 0xFFE9E9EE;
        if (isBlack(context)) return 0xFF000000;
        return shade(accent(context), 13);
    }
    public static int circleTop(Context context) {
        if (isLight(context)) return 0xFFFFFFFF;
        if (isBlack(context)) return 0xFF1C1C1E;
        return shade(accent(context), 74);
    }
    public static int circleMid(Context context) {
        if (isLight(context)) return 0xFFF0F0F4;
        if (isBlack(context)) return 0xFF121214;
        return shade(accent(context), 47);
    }
    public static int circleBottom(Context context) {
        if (isLight(context)) return 0xFFE2E2E9;
        if (isBlack(context)) return 0xFF0A0A0B;
        return shade(accent(context), 32);
    }
    public static int fieldBg(Context context) {
        if (isLight(context)) return 0xFFFFFFFF;
        if (isBlack(context)) return 0xFF141416;
        return shade(accent(context), 29);
    }

    /** Fundo da tela tingido pelo tema, na claridade da previa. */
    public static int bg(Context context) { return bgMid(context); }

    /** Superficie de cartoes/botoes tingida pelo tema. */
    public static int surface(Context context) {
        if (isLight(context)) return 0xFFFFFFFF;
        if (isBlack(context)) return 0xFF161618;
        return shade(accent(context), 47);
    }

    public static int surface2(Context context) {
        if (isLight(context)) return 0xFFF0F0F4;
        if (isBlack(context)) return 0xFF202024;
        return shade(accent(context), 61);
    }

    public static int border(Context context) {
        if (isLight(context)) return 0xFFD5D5DE;
        if (isBlack(context)) return 0xFF3A3A3E;
        return shade(accent(context), 120);
    }

    /** Superficie em gradiente tingido (nada de cor chapada). */
    public static GradientDrawable surfaceGradient(Context context, float radiusDp,
                                                   float density) {
        int a = accent(context);
        int[] colors = isLight(context)
            ? new int[]{0xFFFFFFFF, 0xFFF0F0F4}
            : isBlack(context) ? new int[]{0xFF1E1E20, 0xFF121214}
            : new int[]{shade(a, 61), shade(a, 39)};
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            colors);
        d.setCornerRadius(radiusDp * density);
        int a2 = accent2(context);
        d.setStroke(Math.max(1, Math.round(density)),
            isLight(context) ? 0xFFD5D5DE
                : Color.argb(64, Color.red(a2), Color.green(a2), Color.blue(a2)));
        return d;
    }

    /** Gradiente cheio da cor (foco/selecionado), sem lavar pra branco. */
    public static GradientDrawable fullGradient(int color, float radiusDp, float density) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{blend(color, -0.0), blend(color, 0.28)});
        d.setCornerRadius(radiusDp * density);
        return d;
    }
}
