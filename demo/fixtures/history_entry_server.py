"""Isolated HTTPS fixture. Writes only the public QA CA to the requested file.
In a disposable debug checkout, trust that CA for localhost/127.0.0.1 only.
Use adb reverse tcp:18751 tcp:18751. No merchant credentials or remote APIs.
"""
import argparse
import hashlib
import io
import json
import ssl
import subprocess
import tempfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qsl, urlsplit
from PIL import Image

parser = argparse.ArgumentParser()
parser.add_argument("--openssl", required=True)
parser.add_argument("--ca", required=True, type=Path)
parser.add_argument("--log", required=True, type=Path)
args = parser.parse_args()
ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
with tempfile.TemporaryDirectory() as work:
    def openssl(*parts):
        subprocess.run([args.openssl, *parts], cwd=work, check=True, stdout=subprocess.DEVNULL,
                       stderr=subprocess.DEVNULL)
    openssl("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2", "-subj", "/CN=Local QA CA",
            "-keyout", "ca.key", "-out", "ca.pem", "-addext", "basicConstraints=critical,CA:TRUE")
    openssl("req", "-newkey", "rsa:2048", "-nodes", "-subj", "/CN=localhost", "-keyout", "leaf.key", "-out", "leaf.csr")
    Path(work,"extensions").write_text("subjectAltName=DNS:localhost,IP:127.0.0.1\nextendedKeyUsage=serverAuth\nbasicConstraints=CA:FALSE\n",encoding="ascii")
    openssl("x509", "-req", "-in", "leaf.csr", "-CA", "ca.pem", "-CAkey", "ca.key", "-CAcreateserial",
            "-days", "2", "-extfile", "extensions", "-out", "leaf.pem")
    args.ca.parent.mkdir(parents=True, exist_ok=True)
    args.ca.write_bytes(Path(work,"ca.pem").read_bytes())
    ctx.load_cert_chain(str(Path(work,"leaf.pem")),str(Path(work,"leaf.key")))

image = io.BytesIO()
Image.new("RGB",(80,80),(49,104,128)).save(image,"PNG")
class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def respond(self, kind, body, status=200):
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        parsed = urlsplit(self.path)
        params = dict(parse_qsl(parsed.query, keep_blank_values=True))
        if parsed.path.startswith("/fixture/scenario/"):
            value = parsed.path.rsplit("/",1)[1]
            if value not in {"zh","fr","empty","unavailable","expired","foreign"}:
                self.respond("text/plain", b"bad case", 400)
                return
            self.server.scenario = value
            self.respond("text/plain", b"ready")
            return
        if parsed.path == "/openapi/v4/game/slot":
            label = self.server.scenario
            params["ts"] = self.headers.get("ts","")
            def sign(values):
                joined = "&".join(f"{k}={values[k]}" for k in sorted(values))
                return hashlib.sha256(("fixture-only-key"+joined).encode()).hexdigest()
            extended = dict(params, client_id="local-test")
            if self.headers.get("x-user-ip"):
                extended["user_ip"] = self.headers["x-user-ip"]
            valid = (self.headers.get("x-md-global-cid") == "local-test" and
                     self.headers.get("sign") == sign(params) and self.headers.get("sign-v2") == sign(extended))
            if not valid:
                self.respond("application/json", b'{"code":403}', 403)
                return
            host = "127.0.0.1" if label == "fr" else "localhost"
            origin = "https://" + host + ":18751"
            lang = "fr" if label == "fr" else "zh"
            detail = params.get("app_ids") == "only-one"
            source = "detail" if detail else "initial"
            history_origin = "https://127.0.0.1:18751" if label == "foreign" else origin
            history = f"{history_origin}/{lang}/recetlyplayed?via={source}&field=a%2Fb&field=b#panel"
            hall = origin + "/zh/recetlyplayed?via=hall#lobby"
            games = [{"id":"only-one","link":origin+"/en/game/only-one","detail":{"name":"Fixture tile","icon":origin+"/icon.png"}}] if detail and label != "expired" else []
            data = {"total":len(games),"request_id":"qa-response","items":games,"history_url":history,"hall_url":hall}
            self.respond("application/json",json.dumps({"code":200,"data":data}).encode())
            record = {"scenario":label,"request":"signed component","batch":detail}
        elif parsed.path=="/icon.png":
            self.respond("image/png",image.getvalue())
            return
        else:
            self.respond("text/html",b"<html><title>History fixture</title><body>Local history fixture</body></html>")
            if not parsed.path.endswith("/recetlyplayed"): return
            record = {"scenario":self.server.scenario,"host":self.headers.get("Host"),"destination":self.path}
        with args.log.open("a",encoding="utf-8") as out:
            out.write(json.dumps(record)+"\n")

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length",0)))
        self.respond("application/json",b'{"code":200}')

server = ThreadingHTTPServer(("127.0.0.1",18751),Handler)
server.scenario = "zh"
server.socket = ctx.wrap_socket(server.socket, server_side=True)
server.serve_forever()
