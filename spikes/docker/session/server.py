import hashlib
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        query = parse_qs(urlparse(self.path).query)
        name = query.get("username", ["Player"])[0]
        uuid = hashlib.md5(("OfflinePlayer:" + name).encode()).hexdigest()
        body = json.dumps({"id": uuid, "name": name, "properties": []}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
        print("hasJoined", name, flush=True)

    def log_message(self, fmt, *args):
        pass


HTTPServer(("0.0.0.0", 8089), Handler).serve_forever()
