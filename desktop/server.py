from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import secrets, ssl, json, ipaddress, subprocess as sp, os, time, threading, sys, datetime
from cryptography import x509
from cryptography.hazmat.primitives import serialization, hashes
from cryptography.hazmat.primitives.asymmetric import rsa
import engine

root = Path(__file__).resolve().parent
runtime = root / "state"
runtime.mkdir(mode=0o700, exist_ok=True)
os.chdir(runtime)
os.umask(0o077)


def out(*args):
    return sp.check_output(args, timeout=3, text=True).strip()


route = next(
    r
    for r in json.loads(out("ip", "-j", "-4", "route"))
    if r.get("dst") == "default" and "prefsrc" in r
)
host = route["prefsrc"]
net = ipaddress.ip_network(
    next(
        r["dst"]
        for r in json.loads(out("ip", "-j", "-4", "route"))
        if r.get("prefsrc") == host and r.get("scope") == "link"
    )
)
assert net.is_private and not net.is_loopback
url = "https://" + host + ":8766"
if not Path("cert.pem").exists() or Path("address").read_text() != host:
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    name = x509.Name([x509.NameAttribute(x509.NameOID.COMMON_NAME, host)])
    now = datetime.datetime.now(datetime.timezone.utc)
    cert = (
        x509.CertificateBuilder()
        .subject_name(name)
        .issuer_name(name)
        .public_key(key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - datetime.timedelta(days=1))
        .not_valid_after(now + datetime.timedelta(days=360))
        .add_extension(
            x509.SubjectAlternativeName([x509.IPAddress(ipaddress.ip_address(host))]),
            False,
        )
        .add_extension(x509.BasicConstraints(ca=False, path_length=None), True)
        .sign(key, hashes.SHA256())
    )
    Path("key.pem").write_bytes(
        key.private_bytes(
            serialization.Encoding.PEM,
            serialization.PrivateFormat.PKCS8,
            serialization.NoEncryption(),
        )
    )
    Path("cert.pem").write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    Path("address").write_text(host)
ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
ctx.load_cert_chain("cert.pem", "key.pem")
busy = threading.Lock()
attempts = []
tickets = {}


def focus():
    if (
        out(
            "gdbus",
            "call",
            "--session",
            "--dest",
            "org.gnome.ScreenSaver",
            "--object-path",
            "/org/gnome/ScreenSaver",
            "--method",
            "org.gnome.ScreenSaver.GetActive",
        )
        != "(false,)"
    ):
        raise ValueError("电脑已锁屏")
    w = out("xdotool", "getactivewindow")
    cls = out("xprop", "-id", w, "WM_CLASS").lower()
    if not any(
        i in cls
        for i in [
            "firefox",
            "chrome",
            "chromium",
            "vivaldi",
            "microsoft-edge",
            "gedit",
            "texteditor",
            "libreoffice",
            "codex",
            "wechat",
            "weixin",
            "mousepad",
        ]
    ) or any(i in cls for i in ["terminal", "password", "keepass"]):
        raise ValueError("当前窗口未获准输入，请切换到浏览器或文本编辑器")
    return w


def action(kind, w):
    if focus() != w:
        raise ValueError("窗口已切换，请重新确认")
    sp.run(["xdotool", "key", "--clearmodifiers", kind], check=True, timeout=3)


def api(path, data, auth):
    now = time.monotonic()
    if path == "pair":
        attempts[:] = [t for t in attempts if now - t < 60]
        if len(attempts) >= 6:
            raise ValueError("请一分钟后再试")
        attempts.append(now)
        p = Path("pin")
        if (
            not p.exists()
            or time.time() - p.stat().st_mtime > 600
            or not secrets.compare_digest(data, p.read_bytes())
        ):
            raise ValueError("配对码不正确或已过期，请在电脑重新打开配对")
        p.unlink()
        token = secrets.token_hex(32)
        Path("token").write_text(token)
        tickets.clear()
        return dict(token=token)
    if (
        not Path("token").exists()
        or Path("token").stat().st_size != 64
        or not secrets.compare_digest(auth, "Bearer " + Path("token").read_text())
    ):
        return dict(pair=True)
    if path == "ping":
        return dict(ok=True)
    if path in ("version", "upgrade"):
        import base64

        info = json.loads(Path("release.json").read_text())
        if path == "upgrade":
            info["apk"] = base64.b64encode(Path("release.apk").read_bytes()).decode()
        return info
    if path == "style":
        j = json.loads(data)
        return dict(text=engine.polish(j["text"], j["mode"]))
    if path == "remote":
        if (
            out(
                "gdbus",
                "call",
                "--session",
                "--dest",
                "org.gnome.ScreenSaver",
                "--object-path",
                "/org/gnome/ScreenSaver",
                "--method",
                "org.gnome.ScreenSaver.GetActive",
            )
            != "(false,)"
        ):
            raise ValueError("电脑已锁屏")
        k = data.decode()
        shortcuts = {
            "select": "ctrl+a",
            "copy": "ctrl+c",
            "paste": "ctrl+v",
            "undo": "ctrl+z",
            "find": "ctrl+f",
            "save": "ctrl+s",
            "next": "ctrl+Tab",
            "prev": "ctrl+shift+Tab",
            "redo": "ctrl+shift+z",
        }
        media = {
            "louder": "XF86AudioRaiseVolume",
            "softer": "XF86AudioLowerVolume",
            "mute": "XF86AudioMute",
            "play": "XF86AudioPlay",
            "switch": "alt+Tab",
            "screen": "Print",
        }
        if k in shortcuts:
            action(shortcuts[k], focus())
        elif k in media:
            sp.run(
                ["xdotool", "key", "--clearmodifiers", media[k]], check=True, timeout=3
            )
        elif k == "lock":
            out(
                "gdbus",
                "call",
                "--session",
                "--dest",
                "org.gnome.ScreenSaver",
                "--object-path",
                "/org/gnome/ScreenSaver",
                "--method",
                "org.gnome.ScreenSaver.Lock",
            )
        else:
            raise ValueError("未授权的快捷操作")
        return dict(ok=True)
    if path == "segment":
        if len(data) > 960000:
            raise ValueError("分段过长")
        try:
            return dict(text=engine.transcribe(data))
        except ValueError:
            return dict(text="")
    if path == "start":
        tickets.clear()
        try:
            w = focus()
        except Exception:
            w = ""
        t = secrets.token_hex(16)
        tickets[t] = (now, w)
        return dict(ticket=t)
    if path in ("raw", "ai", "file", "fileai"):
        if path.startswith("file"):
            data = sp.run(
                [
                    "ffmpeg",
                    "-v",
                    "error",
                    "-protocol_whitelist",
                    "pipe",
                    "-i",
                    "pipe:0",
                    "-t",
                    "30",
                    "-ar",
                    "16000",
                    "-ac",
                    "1",
                    "-f",
                    "s16le",
                    "pipe:1",
                ],
                input=data,
                capture_output=True,
                timeout=12,
            ).stdout
        text = engine.transcribe(data[:960000])
        if not text:
            raise ValueError("没有识别到文字，请靠近麦克风重试")
        return dict(
            text=engine.polish(text) if path in ("ai", "fileai") else text, raw=text
        )
    if path == "polish":
        return dict(text=engine.polish(data.decode()))
    if path in ("paste", "copy", "undo", "enter", "submit"):
        j = json.loads(data)
        if path == "copy":
            if (
                out(
                    "gdbus",
                    "call",
                    "--session",
                    "--dest",
                    "org.gnome.ScreenSaver",
                    "--object-path",
                    "/org/gnome/ScreenSaver",
                    "--method",
                    "org.gnome.ScreenSaver.GetActive",
                )
                != "(false,)"
            ):
                raise ValueError("电脑已锁屏")
        elif j.get("ticket"):
            stamp, w = tickets.pop(j["ticket"], (0, ""))
            if now - stamp > 3600 or not w or w != focus():
                raise ValueError("已停止自动输入，请选好电脑窗口后点发送")
        else:
            w = focus()
        if path in ("paste", "copy", "submit"):
            text = j["text"].strip()
            if not 0 < len(text) <= 50000 or not text.replace("\n", "").isprintable():
                raise ValueError("请检查文字长度或特殊字符")
            sp.run(
                ["xclip", "-selection", "clipboard", "-i"],
                input=text.encode(),
                stdout=sp.DEVNULL,
                stderr=sp.DEVNULL,
                check=True,
                timeout=3,
            )
            if path in ("paste", "submit"):
                action("ctrl+v", w)
            if path == "submit":
                time.sleep(0.3)
                action("Return", w)
        else:
            action({"undo": "ctrl+z", "enter": "Return"}[path], w)
        return dict(ok=True)
    raise ValueError("无效操作")


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send(self, data, mime="application/json"):
        self.send_response(200)
        self.send_header("Content-Type", mime + "; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header(
            "Content-Security-Policy",
            "default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'",
        )
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path == "/" and self.headers.get("Host") == url[8:]:
            self.send((root / "index.html").read_bytes(), "text/html")
        else:
            self.send_error(404)

    def do_POST(self):
        size = int(self.headers.get("Content-Length", "0"))
        if (
            not 0 <= size <= 5000000
            or self.headers.get("Origin") != url
            or self.headers.get("Host") != url[8:]
        ):
            return self.send_error(403)
        payload = self.rfile.read(size)
        try:
            with busy:
                r = api(self.path[1:], payload, self.headers.get("Authorization", ""))
        except ValueError as e:
            r = dict(error=str(e)[:100])
        except Exception:
            r = dict(error="操作失败，请检查电脑窗口和录音格式")
        self.send(json.dumps(r).encode())


class Server(ThreadingHTTPServer):
    def verify_request(self, s, a):
        return ipaddress.ip_address(a[0]) in net

    def process_request_thread(self, s, a):
        s.settimeout(15)
        try:
            super().process_request_thread(ctx.wrap_socket(s, server_side=True), a)
        except OSError:
            s.close()


Server((host, 8766), Handler).serve_forever()
