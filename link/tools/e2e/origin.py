#!/usr/bin/env python3
"""A video site for relay-e2e.sh: every file wants the cookie and the Referer, and /live/ is a sliding playlist."""
import http.server, os, re, socketserver, ssl, sys, time

root, port_file = sys.argv[1], sys.argv[2]
cert = sys.argv[3] if len(sys.argv) > 3 else None
started = {}

class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def send(self, code, body, kind, more=()):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        for k, v in more:
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        path = self.path.split("?")[0]
        if "sid=letmein" not in self.headers.get("Cookie", "") or self.headers.get("Referer") != "https://videosite.example/":
            return self.send(403, b"<html>no</html>", "text/html")
        if path == "/live/index.m3u8":
            # two second pieces appear one after the other, four are listed, the list ends when they run out
            n = int((time.time() - started.setdefault("live", time.time())) / 2)
            pieces = sorted((f for f in os.listdir(os.path.join(root, "live")) if f.endswith(".ts")), key=lambda f: int(re.sub(r"\D", "", f)))
            last = min(n + 3, len(pieces))
            first = max(0, last - 4)
            text = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:%d\n" % first
            text += "".join("#EXTINF:2.0,\n%s\n" % p for p in pieces[first:last])
            if last == len(pieces):
                text += "#EXT-X-ENDLIST\n"
            return self.send(200, text.encode(), "application/x-mpegurl")
        file = os.path.normpath(os.path.join(root, path.lstrip("/")))
        if not file.startswith(root) or not os.path.isfile(file):
            return self.send(404, b"", "text/plain")
        data = open(file, "rb").read()
        kind = {"m3u8": "application/vnd.apple.mpegurl", "mp4": "video/mp4", "ts": "video/mp2t", "m4s": "video/mp4", "key": "application/octet-stream"}.get(file.rsplit(".", 1)[-1], "application/octet-stream")
        m = re.match(r"bytes=(\d+)-(\d*)$", self.headers.get("Range", ""))
        if m:
            a = int(m.group(1))
            b = min(int(m.group(2)) if m.group(2) else len(data) - 1, len(data) - 1)
            return self.send(206, data[a:b + 1], kind, [("Content-Range", "bytes %d-%d/%d" % (a, b, len(data))), ("Accept-Ranges", "bytes")])
        self.send(200, data, kind, [("Accept-Ranges", "bytes")])

class S(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    def handle_error(self, *a):
        pass

s = S(("127.0.0.1", 0), H)
if cert:
    c = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    c.load_cert_chain(cert, cert)
    s.socket = c.wrap_socket(s.socket, server_side=True)
open(port_file, "w").write(str(s.server_address[1]))
s.serve_forever()
