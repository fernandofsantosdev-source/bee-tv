package br.com.nexustv.app;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(BeeAudioPlugin.class);
        registerPlugin(BeeCastPlugin.class);
        registerPlugin(BeePlayerPlugin.class);
        registerPlugin(BeeUpdatePlugin.class);
        registerPlugin(BeeLanPlugin.class);
        registerPlugin(BeeCatalogPlugin.class);
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawable(
            new android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK));
        getWindow().getDecorView().setBackgroundColor(android.graphics.Color.BLACK);
        try {
            getBridge().getWebView().setBackgroundColor(android.graphics.Color.BLACK);
        } catch (Exception ignored) {}
        hideSystemBars();
    }

    /** Botao voltar do controle/celular: volta uma tela dentro do app.
     *  So sai (minimiza) quando ja esta na home. */
    @Override
    public void onBackPressed() {
        try {
            getBridge().getWebView().evaluateJavascript(
                "window.__beeBack ? window.__beeBack() : false",
                value -> {
                    if (!"true".equals(value)) moveTaskToBack(true);
                });
        } catch (Exception e) {
            moveTaskToBack(true);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    /** Tela cheia de verdade: some relógio, bateria e botões do celular.
     *  Arrastar da borda mostra por instantes e some sozinho. */
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }
}
