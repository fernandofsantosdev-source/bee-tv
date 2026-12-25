package br.com.nexustv.app;

import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import org.json.JSONArray;

/**
 * Som do aparelho de verdade: volume do sistema (STREAM_MUSIC) e
 * equalizador/efeitos nativos do Android na saída de áudio (sessão 0).
 * Não depende do painel/stream, então funciona mesmo quando o servidor
 * bloqueia o processamento de áudio dentro da página.
 */
@CapacitorPlugin(name = "BeeAudio")
public class BeeAudioPlugin extends Plugin {
    private static Equalizer equalizer;
    private static BassBoost bassBoost;
    private static Virtualizer virtualizer;
    private static LoudnessEnhancer loudness;
    private static boolean effectsTried = false;
    private static String effectsError = "";
    private static BeeAudioPlugin instance;
    private static int sessionId = 0;
    private static double[] lastBands = new double[5];
    private static int lastBass = 0, lastSurround = 0, lastLoudness = 0;

    @Override
    public void load() { instance = this; }

    /** Chamado pelo player nativo: efeitos passam a valer na sessao dele. */
    public static void attachSession(int session) {
        if (session == 0 || session == sessionId) return;
        synchronized (BeeAudioPlugin.class) {
            sessionId = session;
            releaseEffects();
            effectsTried = false;
            ensureEffects();
            applyLast();
        }
    }

    private static synchronized void releaseEffects() {
        try { if (equalizer != null) equalizer.release(); } catch (Throwable ignored) {}
        try { if (bassBoost != null) bassBoost.release(); } catch (Throwable ignored) {}
        try { if (virtualizer != null) virtualizer.release(); } catch (Throwable ignored) {}
        try { if (loudness != null) loudness.release(); } catch (Throwable ignored) {}
        equalizer = null; bassBoost = null; virtualizer = null; loudness = null;
    }

    private static synchronized void applyLast() {
        try {
            if (equalizer != null) {
                short[] range = equalizer.getBandLevelRange();
                for (short i = 0; i < equalizer.getNumberOfBands(); i++) {
                    double db = i < lastBands.length ? lastBands[i] : 0;
                    equalizer.setBandLevel(i, (short) Math.max(range[0],
                        Math.min(range[1], Math.round(db * 100))));
                }
                equalizer.setEnabled(true);
            }
            if (bassBoost != null) {
                bassBoost.setStrength((short) (lastBass * 10));
                bassBoost.setEnabled(lastBass > 0);
            }
            if (virtualizer != null) {
                virtualizer.setStrength((short) (lastSurround * 10));
                virtualizer.setEnabled(lastSurround > 0);
            }
            if (loudness != null) {
                loudness.setTargetGain(lastLoudness * 12);
                loudness.setEnabled(lastLoudness > 0);
            }
        } catch (Throwable ignored) {}
    }

    /** Ponte pro painel de som do player nativo. */
    public static void applyEqNative(double[] bands, int bass, int surround, int loudness) {
        synchronized (BeeAudioPlugin.class) {
            if (bands != null) {
                for (int i = 0; i < Math.min(5, bands.length); i++) lastBands[i] = bands[i];
            }
            lastBass = Math.max(0, Math.min(100, bass));
            lastSurround = Math.max(0, Math.min(100, surround));
            lastLoudness = Math.max(0, Math.min(100, loudness));
            ensureEffects();
            applyLast();
        }
    }

    public static double[] currentBands() {
        return lastBands.clone();
    }

    public static int[] currentExtras() {
        return new int[]{lastBass, lastSurround, lastLoudness};
    }

    private AudioManager audioManager() {
        return (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
    }

    private static synchronized void ensureEffects() {
        if (effectsTried) return;
        effectsTried = true;
        try { equalizer = new Equalizer(0, sessionId); equalizer.setEnabled(true); }
        catch (Throwable e) { effectsError = "equalizador: " + e.getMessage(); }
        try { bassBoost = new BassBoost(0, sessionId); bassBoost.setEnabled(true); }
        catch (Throwable e) { if (effectsError.isEmpty()) effectsError = "grave: " + e.getMessage(); }
        try { virtualizer = new Virtualizer(0, sessionId); virtualizer.setEnabled(true); }
        catch (Throwable e) { if (effectsError.isEmpty()) effectsError = "ambiente: " + e.getMessage(); }
        try { loudness = new LoudnessEnhancer(sessionId); loudness.setEnabled(true); }
        catch (Throwable e) { if (effectsError.isEmpty()) effectsError = "volume: " + e.getMessage(); }
    }

    @PluginMethod
    public void getVolume(PluginCall call) {
        AudioManager am = audioManager();
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        JSObject ret = new JSObject();
        ret.put("percent", max > 0 ? Math.round(cur * 100f / max) : 0);
        ret.put("current", cur);
        ret.put("max", max);
        call.resolve(ret);
    }

    @PluginMethod
    public void setVolume(PluginCall call) {
        int percent = call.getInt("percent", 50);
        percent = Math.max(0, Math.min(100, percent));
        AudioManager am = audioManager();
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int target = Math.round(percent * max / 100f);
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
        JSObject ret = new JSObject();
        ret.put("percent", max > 0 ? Math.round(target * 100f / max) : 0);
        call.resolve(ret);
    }

    /** bands: 5 valores em dB (-12..12). bass/surround: 0..100. loudness: 0..100. */
    @PluginMethod
    public void setEq(PluginCall call) {
        ensureEffects();
        try {
            JSONArray b = call.getArray("bands");
            if (b != null) for (int i = 0; i < Math.min(5, b.length()); i++) lastBands[i] = b.optDouble(i, 0);
            lastBass = Math.max(0, Math.min(100, call.getInt("bass", 0)));
            lastSurround = Math.max(0, Math.min(100, call.getInt("surround", 0)));
            lastLoudness = Math.max(0, Math.min(100, call.getInt("loudness", 0)));
        } catch (Throwable ignored) {}
        JSObject ret = new JSObject();
        boolean eqOk = false;
        try {
            JSONArray bands = call.getArray("bands");
            if (equalizer != null && bands != null) {
                short numBands = equalizer.getNumberOfBands();
                short[] range = equalizer.getBandLevelRange();
                for (short i = 0; i < numBands; i++) {
                    double db = i < bands.length() ? bands.optDouble(i, 0) : 0;
                    short level = (short) Math.max(range[0], Math.min(range[1], Math.round(db * 100)));
                    equalizer.setBandLevel(i, level);
                }
                equalizer.setEnabled(true);
                eqOk = true;
            }
        } catch (Throwable e) {
            effectsError = "equalizador: " + e.getMessage();
        }
        try {
            if (bassBoost != null) {
                int bass = Math.max(0, Math.min(100, call.getInt("bass", 0)));
                bassBoost.setStrength((short) (bass * 10));
                bassBoost.setEnabled(bass > 0);
            }
        } catch (Throwable ignored) {}
        try {
            if (virtualizer != null) {
                int surround = Math.max(0, Math.min(100, call.getInt("surround", 0)));
                virtualizer.setStrength((short) (surround * 10));
                virtualizer.setEnabled(surround > 0);
            }
        } catch (Throwable ignored) {}
        try {
            if (loudness != null) {
                int loud = Math.max(0, Math.min(100, call.getInt("loudness", 0)));
                // 0..100 -> 0..1200 mB de ganho (com limitador interno do Android)
                loudness.setTargetGain(loud * 12);
                loudness.setEnabled(loud > 0);
            }
        } catch (Throwable ignored) {}
        ret.put("eqSupported", eqOk);
        ret.put("bassSupported", bassBoost != null);
        ret.put("surroundSupported", virtualizer != null);
        ret.put("loudnessSupported", loudness != null);
        ret.put("error", effectsError);
        call.resolve(ret);
    }

    @PluginMethod
    public void getEqInfo(PluginCall call) {
        ensureEffects();
        JSObject ret = new JSObject();
        ret.put("eqSupported", equalizer != null);
        if (equalizer != null) {
            try {
                ret.put("bands", (int) equalizer.getNumberOfBands());
                JSArray freqs = new JSArray();
                for (short i = 0; i < equalizer.getNumberOfBands(); i++) {
                    freqs.put(equalizer.getCenterFreq(i) / 1000);
                }
                ret.put("freqs", freqs);
            } catch (Throwable ignored) {}
        }
        ret.put("error", effectsError);
        call.resolve(ret);
    }
}
