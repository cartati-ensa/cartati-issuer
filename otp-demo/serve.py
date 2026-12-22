#!/usr/bin/env python3
"""Serveur de démo porteur (CFL-48) : fichiers statiques + proxy /api/** vers la Gateway.

But : même origine pour le navigateur (pas de CORS) sans modifier la Gateway. Lié à 127.0.0.1
uniquement ; ne relaie que vers la Gateway configurée. Aucun secret, aucune donnée réelle.

Usage :
    OTP_DEMO_GATEWAY=http://localhost:8080 python3 serve.py [port]
Puis ouvrir http://127.0.0.1:<port>/ (port par défaut : 8090).
"""
import os
import sys
import urllib.request
import urllib.error
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

GATEWAY = os.environ.get("OTP_DEMO_GATEWAY", "http://localhost:8080").rstrip("/")
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8090
STATIC_DIR = os.path.dirname(os.path.abspath(__file__))
FORWARD_HEADERS = ("content-type", "authorization", "x-correlation-id")


class Handler(BaseHTTPRequestHandler):
    def _static(self, path):
        if path in ("", "/"):
            path = "/index.html"
        target = os.path.normpath(os.path.join(STATIC_DIR, path.lstrip("/")))
        if not target.startswith(STATIC_DIR) or not os.path.isfile(target):
            self.send_error(404)
            return
        ctype = {".html": "text/html; charset=utf-8", ".js": "application/javascript",
                 ".css": "text/css", ".svg": "image/svg+xml", ".woff2": "font/woff2"}.get(os.path.splitext(target)[1], "application/octet-stream")
        with open(target, "rb") as fh:
            data = fh.read()
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _proxy(self, method):
        length = int(self.headers.get("Content-Length", 0) or 0)
        body = self.rfile.read(length) if length else None
        req = urllib.request.Request(GATEWAY + self.path, data=body, method=method)
        for name in FORWARD_HEADERS:
            value = self.headers.get(name)
            if value:
                req.add_header(name, value)
        try:
            with urllib.request.urlopen(req) as resp:
                self._relay(resp.status, resp.headers.get("Content-Type"), resp.read())
        except urllib.error.HTTPError as err:
            self._relay(err.code, err.headers.get("Content-Type"), err.read())
        except urllib.error.URLError as err:
            self._relay(502, "text/plain", str(err.reason).encode())

    def _relay(self, status, ctype, data):
        self.send_response(status)
        self.send_header("Content-Type", ctype or "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path.startswith("/api/"):
            self._proxy("GET")
        else:
            self._static(self.path)

    def do_POST(self):
        if self.path.startswith("/api/"):
            self._proxy("POST")
        else:
            self.send_error(404)

    def log_message(self, *args):
        pass  # pas de log (évite d'imprimer des en-têtes/jetons)


if __name__ == "__main__":
    print(f"Démo porteur sur http://127.0.0.1:{PORT}/  (Gateway: {GATEWAY})")
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
