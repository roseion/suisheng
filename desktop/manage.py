from pathlib import Path
import subprocess as sp, os, secrets, hashlib, ssl
import gi

gi.require_version("Gtk", "3.0")
from gi.repository import Gtk

os.chdir(Path(__file__).resolve().parent / "state")
os.umask(0o077)
url = "https://" + Path("address").read_text() + ":8766/"
pin = "%06d" % secrets.randbelow(1000000)
Path("pin").write_text(pin)
sp.run(["qrencode", "-s", "7", "-o", "pair.png", url], check=True)
fp = (
    hashlib.sha256(ssl.PEM_cert_to_DER_cert(Path("cert.pem").read_text()))
    .hexdigest()
    .upper()
)
d = Gtk.Dialog(title="随声 · 手机配对")
d.set_border_width(18)
b = d.get_content_area()


def label(t):
    l = Gtk.Label()
    l.set_markup(t)
    b.pack_start(l, False, False, 5)


label("<big>在随声输入中填写配对码，或用浏览器扫码</big>")
b.pack_start(Gtk.Image.new_from_file("pair.png"), False, False, 0)
label(url)
label('<span size="xx-large" weight="bold">' + pin[:3] + "  " + pin[3:] + "</span>")
label("一次性配对码 · 10 分钟有效 · 关闭窗口后失效")
label("请核对本机地址和证书 SHA-256 指纹\n<tt>" + fp[:32] + "\n" + fp[32:] + "</tt>")
label("成功配对会替换旧手机。关闭此窗口不会断开已配对手机。")
d.add_button("取消已配对手机", 1)
d.add_button("关闭", 0)
d.show_all()
if d.run() == 1:
    Path("token").unlink(missing_ok=True)
if Path("pin").exists() and Path("pin").read_text() == pin:
    Path("pin").unlink()
