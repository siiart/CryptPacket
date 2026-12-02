import hashlib
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse


HOST = "http://localhost:8089"


def discovery():
    def ep(uri):
        return {"endpoints": {name: {"uri": u} for name, u in uri.items()}}

    return {
        "environment": "spike",
        "product": "minecraft",
        "discovery": {
            "authentication": ep({"getPublicKeys": HOST + "/publickeys", "loginXbox": HOST + "/login"}),
            "session": ep({
                "getProfileById": HOST + "/session/minecraft/profile/{profileId}",
                "verify": HOST + "/session/minecraft/hasJoined",
                "join": HOST + "/session/minecraft/join",
            }),
            "player": ep({
                "updatePresence": HOST + "/presence",
                "sendReport": HOST + "/report",
                "getAttributes": HOST + "/player/attributes",
                "getFriends": HOST + "/friends",
                "getCertificates": HOST + "/player/certificates",
                "updateAttributes": HOST + "/player/attributes",
                "updateFriends": HOST + "/friends",
                "getBlocklist": HOST + "/privacy/blocklist",
            }),
            "profiles": {"endpoints": {
                "getManyByName": {"uri": HOST + "/profiles"},
                "getByName": {"uri": HOST + "/users/profiles/minecraft/{name}"},
                "getTexture": {"validUris": []},
            }},
            "telemetry": ep({"sendEvents": HOST + "/events"}),
            "signaling": ep({"getConfiguration": HOST + "/signaling", "connect": "{signalingUri}/connect"}),
        },
    }


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        path = urlparse(self.path).path
        if path == "/minecraft/client":
            self.reply(discovery())
            return
        if path not in ("/hasJoined", "/session/minecraft/hasJoined"):
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        query = parse_qs(urlparse(self.path).query)
        name = query.get("username", ["Player"])[0]
        uuid = hashlib.md5(("OfflinePlayer:" + name).encode()).hexdigest()
        self.reply({"id": uuid, "name": name, "properties": []})
        print("hasJoined", name, flush=True)

    def reply(self, value):
        body = json.dumps(value).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        self.rfile.read(length)
        self.send_response(204)
        self.end_headers()
        print("join", self.path, flush=True)

    def log_message(self, fmt, *args):
        pass


def serve_tls():
    # BungeeCord has the session server's host name built in; verify-server.ps1 -Online gives this container that
    # name (a network alias) and a matching certificate under /certs.
    import os
    import ssl
    import threading

    if not os.path.exists("/certs/cert.pem"):
        return
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain("/certs/cert.pem", "/certs/key.pem")
    server = HTTPServer(("0.0.0.0", 443), Handler)
    server.socket = context.wrap_socket(server.socket, server_side=True)
    threading.Thread(target=server.serve_forever, daemon=True).start()


serve_tls()
HTTPServer(("0.0.0.0", 8089), Handler).serve_forever()
