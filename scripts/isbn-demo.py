#!/usr/bin/env python3
"""Provedor HTTP local para reproduzir enriquecimento e indisponibilidade de ISBN."""
import argparse
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--unavailable", action="store_true", help="Responder HTTP 503")
args = parser.parse_args()


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if args.unavailable:
            status, body = 503, {"error": "indisponibilidade simulada"}
        elif self.path == "/isbn/9788522136608.json":
            status, body = 200, {
                "title": "Cálculo - Volume 1",
                "authors": [{"key": "/authors/OL123A"}],
            }
        elif self.path == "/authors/OL123A.json":
            status, body = 200, {"name": "James Stewart"}
        else:
            status, body = 404, {"error": "ISBN não encontrado"}
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


if __name__ == "__main__":
    print("Provedor demonstrativo em http://127.0.0.1:8099", flush=True)
    ThreadingHTTPServer(("127.0.0.1", 8099), Handler).serve_forever()
