#!/usr/bin/env python3
"""Encaminha TCP local -> proxy do tunel Tailscale (porta 3130) -> box.
Uso: adb-forward.py <ip-tailnet> <porta-remota> <porta-local>"""
import base64, os, socket, sys, threading
from urllib.parse import urlparse

target_host, target_port, local_port = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
proxy = urlparse(os.environ.get("HTTPS_PROXY") or os.environ.get("https_proxy") or "")
proxy_host, proxy_port = proxy.hostname, 3130

def relay(a, b):
    try:
        while True:
            data = a.recv(65536)
            if not data:
                break
            b.sendall(data)
    except OSError:
        pass
    finally:
        for s in (a, b):
            try: s.shutdown(socket.SHUT_RDWR)
            except OSError: pass

def handle(client):
    try:
        upstream = socket.create_connection((proxy_host, proxy_port), timeout=30)
        req = f"CONNECT {target_host}:{target_port} HTTP/1.1\r\nHost: {target_host}:{target_port}\r\n"
        if proxy.username:
            cred = base64.b64encode(f"{proxy.username}:{proxy.password or ''}".encode()).decode()
            req += f"Proxy-Authorization: Basic {cred}\r\n"
        req += "\r\n"
        upstream.sendall(req.encode())
        resp = b""
        while b"\r\n\r\n" not in resp:
            chunk = upstream.recv(4096)
            if not chunk:
                raise OSError("proxy fechou sem responder")
            resp += chunk
        status = resp.split(b"\r\n", 1)[0].decode(errors="replace")
        if " 200" not in status:
            print(f"CONNECT recusado: {status}", flush=True)
            client.close(); upstream.close(); return
        print("tunel aberto", flush=True)
        threading.Thread(target=relay, args=(client, upstream), daemon=True).start()
        relay(upstream, client)
    except Exception as e:
        print(f"erro: {e}", flush=True)
        try: client.close()
        except OSError: pass

server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
server.bind(("127.0.0.1", local_port))
server.listen(8)
print(f"escutando 127.0.0.1:{local_port} -> {target_host}:{target_port}", flush=True)
while True:
    conn, _ = server.accept()
    threading.Thread(target=handle, args=(conn,), daemon=True).start()
