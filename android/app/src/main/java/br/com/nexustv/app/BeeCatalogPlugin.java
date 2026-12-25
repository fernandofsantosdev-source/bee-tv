package br.com.nexustv.app;

import android.content.Intent;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Ponte do catalogo nativo: a interface web exporta catalogo/guia/
 * favoritos pra arquivos internos do app e abre a tela nativa de
 * canais/filmes/series. Ao fechar, devolve favoritos e posicoes
 * assistidas pra interface sincronizar historico/favoritos.
 */
@CapacitorPlugin(name = "BeeCatalog")
public class BeeCatalogPlugin extends Plugin {

    @PluginMethod
    public void writeFile(PluginCall call) {
        String name = call.getString("name", "");
        String content = call.getString("content", "");
        if (!name.matches("[a-z]+\\.json")) {
            call.reject("nome invalido");
            return;
        }
        new Thread(() -> {
            try {
                File file = new File(getContext().getFilesDir(), name);
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(content.getBytes(StandardCharsets.UTF_8));
                }
                call.resolve(new JSObject().put("ok", true).put("bytes", content.length()));
            } catch (Exception e) {
                call.reject("falha ao gravar " + name, e);
            }
        }).start();
    }

    @PluginMethod
    public void openCatalog(PluginCall call) {
        String tab = call.getString("tab", "movies");
        String title = call.getString("title", "");
        getActivity().runOnUiThread(() -> {
            BeeCatalogActivity.callback = resultJson -> {
                try {
                    call.resolve(JSObject.fromJSONObject(new org.json.JSONObject(resultJson)));
                } catch (Exception e) {
                    call.resolve(new JSObject());
                }
            };
            Intent intent = new Intent(getContext(), BeeCatalogActivity.class);
            intent.putExtra("tab", tab);
            intent.putExtra("title", title);
            intent.putExtra("accent", call.getString("accent", "#FFC400"));
            intent.putExtra("accent2", call.getString("accent2", "#FFD23F"));
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            getActivity().startActivity(intent);
            getActivity().overridePendingTransition(0, 0);
        });
    }
}
