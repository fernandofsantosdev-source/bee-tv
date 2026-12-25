package br.com.nexustv.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import androidx.core.content.FileProvider;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;

/**
 * Atualizacao pelo Wi-Fi local: servidorzinho na TV box, endereco + PIN,
 * celular/PC na mesma rede envia o APK pelo navegador. Usado pela tela
 * nativa de Configuracoes e pelo plugin da versao classica.
 */
public class BeeLanServer {
    public interface Listener {
        void onProgress(int percent);
        void onUploaded();
        void onError(String message);
    }

    private final Context context;
    private final Listener listener;

    public BeeLanServer(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    private ServerSocket server;
    private Thread thread;
    private volatile boolean running = false;
    private String pin = "";
    private final java.util.concurrent.atomic.AtomicInteger activeClients =
        new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger pinFailures =
        new java.util.concurrent.atomic.AtomicInteger();
    private volatile long pinLockedUntil = 0;

    public String start() throws Exception {
        stop();
        pin = String.format("%06d", new SecureRandom().nextInt(1_000_000));
        server = new ServerSocket(0);
        running = true;
        thread = new Thread(this::serveLoop);
        thread.setDaemon(true);
        thread.start();
        return "http://" + localIp() + ":" + server.getLocalPort() + "/";
    }

    public String pin() { return pin; }

    public synchronized void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Throwable ignored) {}
        server = null;
    }

    private String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (java.net.InetAddress addr : Collections.list(ni.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) {}
        return "0.0.0.0";
    }

    private void serveLoop() {
        while (running && server != null && !server.isClosed()) {
            try {
                Socket client = server.accept();
                if (activeClients.incrementAndGet() > 4) {
                    activeClients.decrementAndGet();
                    try { client.close(); } catch (Throwable ignored) {}
                    continue;
                }
                new Thread(() -> {
                    try { handle(client); }
                    finally { activeClients.decrementAndGet(); }
                }).start();
            } catch (Throwable e) {
                if (running) {
                    if (listener != null) listener.onError("servidor Wi-Fi caiu: " + e.getMessage());
                }
            }
        }
    }

    private void handle(Socket client) {
        try (Socket c = client) {
            c.setSoTimeout(120_000);
            InputStream in = new BufferedInputStream(c.getInputStream());
            String head = readHead(in);
            if (head.isEmpty()) return;
            String[] lines = head.split("\r\n");
            String[] first = lines[0].split(" ");
            if (first.length < 2) return;
            String method = first[0];
            String path = first[1];
            long length = 0;
            for (String line : lines) {
                if (line.toLowerCase().startsWith("content-length:")) {
                    length = Long.parseLong(line.substring(15).trim());
                }
            }
            OutputStream out = c.getOutputStream();
            if ("GET".equals(method)) {
                byte[] page = uploadPage().getBytes(StandardCharsets.UTF_8);
                writeResponse(out, 200, "text/html; charset=utf-8", page);
            } else if ("POST".equals(method) && path.startsWith("/upload")) {
                if (System.currentTimeMillis() < pinLockedUntil) {
                    writeResponse(out, 429, "application/json",
                        "{\"ok\":false,\"error\":\"muitas tentativas, espera 1 minuto\"}"
                            .getBytes(StandardCharsets.UTF_8));
                    return;
                }
                if (!path.contains("pin=" + pin)) {
                    if (pinFailures.incrementAndGet() >= 5) {
                        pinFailures.set(0);
                        pinLockedUntil = System.currentTimeMillis() + 60_000;
                    }
                    writeResponse(out, 403, "application/json",
                        "{\"ok\":false,\"error\":\"PIN errado\"}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                File apk = receiveApk(in, length);
                String problem = validate(apk);
                if (problem != null) {
                    writeResponse(out, 400, "application/json",
                        ("{\"ok\":false,\"error\":\"" + problem + "\"}").getBytes(StandardCharsets.UTF_8));
                    if (listener != null) listener.onError(problem);
                    return;
                }
                writeResponse(out, 200, "application/json",
                    "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
                if (listener != null) listener.onUploaded();
                install(apk);
            } else {
                writeResponse(out, 404, "text/plain", "nao achei".getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable e) {
            if (listener != null) listener.onError(
                e.getMessage() != null ? e.getMessage() : "erro na transferencia");
        }
    }

    private String readHead(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int matched = 0;
        int b;
        byte[] end = {'\r', '\n', '\r', '\n'};
        while ((b = in.read()) != -1) {
            buf.write(b);
            matched = (b == end[matched]) ? matched + 1 : (b == '\r' ? 1 : 0);
            if (matched == 4) break;
            if (buf.size() > 65536) break;
        }
        return buf.toString("ISO-8859-1");
    }

    private File receiveApk(InputStream in, long length) throws Exception {
        File out = new File(context.getCacheDir(), "bee-lan-update.apk");
        long done = 0;
        int lastPct = -1;
        byte[] buf = new byte[65536];
        try (FileOutputStream fos = new FileOutputStream(out)) {
            while (done < length) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, length - done));
                if (n <= 0) break;
                fos.write(buf, 0, n);
                done += n;
                int pct = length > 0 ? (int) (done * 100 / length) : 0;
                if (pct != lastPct) {
                    lastPct = pct;
                    if (listener != null) listener.onProgress(pct);
                }
            }
        }
        if (done < length) throw new Exception("transferencia interrompida (" + done + "/" + length + " bytes)");
        return out;
    }

    private String validate(File apk) {
        if (apk.length() < 1_000_000) return "arquivo muito pequeno, nao parece o APK do app";
        PackageInfo info = context.getPackageManager()
            .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
        if (info == null) return "esse arquivo nao e um APK valido";
        if (!context.getPackageName().equals(info.packageName)) {
            return "esse APK e de outro app (" + info.packageName + "), nao do BEE TV";
        }
        return null;
    }

    private void install(File apk) {
        Uri uri = FileProvider.getUriForFile(context,
            context.getPackageName() + ".fileprovider", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    private void writeResponse(OutputStream out, int code, String type, byte[] body) throws Exception {
        String head = "HTTP/1.1 " + code + " OK\r\n"
            + "Content-Type: " + type + "\r\n"
            + "Content-Length: " + body.length + "\r\n"
            + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private String uploadPage() {
        return "<!doctype html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            + "<title>Atualizar BUMBLEE BEE TV</title>"
            + "<style>body{background:#050505;color:#fff;font-family:sans-serif;margin:0;"
            + "display:grid;place-items:center;min-height:100vh;padding:20px;box-sizing:border-box}"
            + ".box{max-width:440px;width:100%;text-align:center}"
            + "h1{font-size:26px}h1 em{color:#FFC400;font-style:normal}"
            + "p{color:#c9c9d4;line-height:1.5}"
            + "input[type=file]{width:100%;padding:18px;background:#14141a;border:1px dashed #FFC400;"
            + "border-radius:14px;color:#fff;box-sizing:border-box;margin:14px 0}"
            + "input[type=text]{width:100%;padding:16px;background:#14141a;border:1px solid #333;"
            + "border-radius:14px;color:#fff;font-size:22px;text-align:center;letter-spacing:6px;box-sizing:border-box}"
            + "button{width:100%;padding:18px;border:0;border-radius:14px;background:#FFC400;"
            + "color:#141414;font-size:18px;font-weight:800;margin-top:14px}"
            + "#bar{height:10px;background:#222;border-radius:99px;overflow:hidden;margin-top:16px;display:none}"
            + "#fill{height:100%;width:0;background:#FFC400;transition:width .2s}"
            + "#msg{margin-top:14px;font-weight:700}</style></head><body><div class=\"box\">"
            + "<h1>BUMBLEE <em>BEE TV</em></h1>"
            + "<p>Envia o APK novo pra TV pelo Wi-Fi.<br>Digita o PIN que aparece na tela da TV, escolhe o arquivo e aperta enviar.</p>"
            + "<input type=\"text\" id=\"pin\" inputmode=\"numeric\" maxlength=\"6\" placeholder=\"PIN da TV\">"
            + "<input type=\"file\" id=\"file\" accept=\".apk,application/vnd.android.package-archive\">"
            + "<button id=\"send\">Enviar pra TV</button>"
            + "<div id=\"bar\"><div id=\"fill\"></div></div><p id=\"msg\"></p>"
            + "<script>"
            + "const $=id=>document.getElementById(id);"
            + "$('send').onclick=()=>{const f=$('file').files[0];const pin=$('pin').value.trim();"
            + "if(!f){$('msg').textContent='Escolhe o arquivo APK primeiro.';return;}"
            + "if(pin.length!==6){$('msg').textContent='Digita o PIN de 6 numeros da TV.';return;}"
            + "$('bar').style.display='block';$('msg').textContent='Enviando '+f.name+'...';"
            + "const x=new XMLHttpRequest();x.open('POST','/upload?pin='+pin);"
            + "x.upload.onprogress=e=>{if(e.lengthComputable)$('fill').style.width=(e.loaded*100/e.total)+'%';};"
            + "x.onload=()=>{try{const r=JSON.parse(x.responseText);"
            + "$('msg').textContent=r.ok?'Pronto! Confirma a instalacao na tela da TV.':'Erro: '+r.error;}"
            + "catch(e){$('msg').textContent='Resposta estranha da TV ('+x.status+').';}};"
            + "x.onerror=()=>{$('msg').textContent='Falhou. Confere se o celular ta no mesmo Wi-Fi da TV.';};"
            + "x.send(f);};"
            + "</script></div></body></html>";
    }
}
