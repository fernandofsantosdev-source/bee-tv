package br.com.nexustv.app;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** Ponte Capacitor pro BeeLanServer (versao classica). */
@CapacitorPlugin(name = "BeeLan")
public class BeeLanPlugin extends Plugin {
    private BeeLanServer server;

    @PluginMethod
    public void start(PluginCall call) {
        try {
            if (server != null) server.stop();
            server = new BeeLanServer(getContext(), new BeeLanServer.Listener() {
                @Override public void onProgress(int percent) {
                    JSObject ev = new JSObject();
                    ev.put("type", "progress");
                    ev.put("percent", percent);
                    notifyListeners("lan", ev);
                }
                @Override public void onUploaded() {
                    JSObject ev = new JSObject();
                    ev.put("type", "uploaded");
                    notifyListeners("lan", ev);
                }
                @Override public void onError(String message) {
                    JSObject ev = new JSObject();
                    ev.put("type", "error");
                    ev.put("message", message);
                    notifyListeners("lan", ev);
                }
            });
            String url = server.start();
            JSObject ret = new JSObject();
            ret.put("url", url);
            ret.put("pin", server.pin());
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("nao consegui abrir a porta na TV");
        }
    }

    @PluginMethod
    public void stop(PluginCall call) {
        if (server != null) server.stop();
        call.resolve();
    }

    @Override
    protected void handleOnDestroy() {
        if (server != null) server.stop();
    }
}
