#!/usr/bin/env python3
"""Local HTTPS speech-service stub (stdlib only).

POST /v1/transcribe  {"recording_id","media_path","language"} -> {"recording_id","content"}
Serves certs/server.crt (SAN localhost) signed by the dev CA from scripts/gen-certs.sh.
"""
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

    def _read_body(self):
        # Java's HttpClient sends small JSON bodies as chunked transfer-encoding rather
        # than a fixed Content-Length; http.server only understands Content-Length by
        # default, so we decode chunked bodies ourselves.
        encoding = self.headers.get("Transfer-Encoding", "")
        if "chunked" in encoding.lower():
            body = b""
            while True:
                size_line = self.rfile.readline().strip()
                if not size_line:
                    continue
                size = int(size_line.split(b";")[0], 16)
                if size == 0:
                    self.rfile.readline()  # trailing CRLF after the last chunk
                    break
                body += self.rfile.read(size)
                self.rfile.readline()  # CRLF after each chunk's data
            return body
        length = int(self.headers.get("Content-Length", 0))
        return self.rfile.read(length)

    def do_POST(self):
        if self.path != "/v1/transcribe":
            return self._send(404, {"error": "not found"})
        try:
            req = json.loads(self._read_body() or b"{}")
        except json.JSONDecodeError:
            return self._send(400, {"error": "invalid json"})
        media = req.get("media_path")
        if not media or not os.path.isfile(media):
            return self._send(422, {"error": "media_path not found"})
        size = os.path.getsize(media)
        content = (f"Transcript: [placeholder transcript for {req.get('recording_id')}, "
                   f"{size} bytes, language {req.get('language')}] "
                   f"Summary: Placeholder summary of the recording.")
        self._send(200, {"recording_id": req.get("recording_id"), "content": content})


if __name__ == "__main__":
    httpd = HTTPServer(("127.0.0.1", PORT), Handler)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(CERT, KEY)
    httpd.socket = ctx.wrap_socket(httpd.socket, server_side=True)
    print(f"Speech stub listening on https://localhost:{PORT}")
    httpd.serve_forever()