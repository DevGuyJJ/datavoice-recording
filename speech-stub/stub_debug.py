#!/usr/bin/env python3
import json
import os
import ssl
from http.server import BaseHTTPRequestHandler, HTTPServer

CERT = os.environ.get("STUB_CERT", "certs/server.crt")
KEY = os.environ.get("STUB_KEY", "certs/server.key")
PORT = int(os.environ.get("STUB_PORT", "8443"))


class Handler(BaseHTTPRequestHandler):
    def _send(self, status, body):
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        if self.path != "/v1/transcribe":
            return self._send(404, {"error": "not found"})
        length = int(self.headers.get("Content-Length", 0))
        print("HEADERS:", dict(self.headers), flush=True)
        body = self.rfile.read(length)
        print("Content-Length:", length, "RAW BODY:", body, flush=True)
        try:
            req = json.loads(body or b"{}")
        except json.JSONDecodeError:
            return self._send(400, {"error": "invalid json"})
        media = req.get("media_path")
        print("media_path received:", repr(media), flush=True)
        if not media or not os.path.isfile(media):
            return self._send(422, {"error": "media_path not found"})
        size = os.path.getsize(media)
        content = "Transcript: placeholder Summary: placeholder"
        self._send(200, {"recording_id": req.get("recording_id"), "content": content})


if __name__ == "__main__":
    httpd = HTTPServer(("127.0.0.1", PORT), Handler)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(CERT, KEY)
    httpd.socket = ctx.wrap_socket(httpd.socket, server_side=True)
    print(f"Speech stub (debug) listening on https://localhost:{PORT}")
    httpd.serve_forever()
