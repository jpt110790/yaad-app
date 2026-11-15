"""Copy web/index.html into the app's assets, swapping online fonts for bundled ones
and loading the Android bridge first. Run before building: python3 tools/build_web.py"""
import re, shutil, pathlib
root = pathlib.Path(__file__).resolve().parent.parent
src = (root / "web" / "index.html").read_text(encoding="utf-8")
out = root / "app" / "src" / "main" / "assets" / "www"
out.mkdir(parents=True, exist_ok=True)
src = re.sub(r'<link rel="preconnect"[^>]*>\s*', "", src)
import base64
fonts_dir = root / "web" / "fonts"
css = (fonts_dir / "fonts.css").read_text(encoding="utf-8")
def inline(m):
    data = base64.b64encode((fonts_dir / m.group(1)).read_bytes()).decode()
    return "url(data:font/woff2;base64," + data + ")"
css = re.sub(r'url\(fonts/([^)]+)\)', inline, css)
src = re.sub(r'<link href="https://fonts\.googleapis\.com[^>]*>', lambda m: "<style>" + css + "</style>", src)
i = src.index("<script>")
src = src[:i] + '<script src="native.js"></script>\n' + src[i:]
(out / "index.html").write_text(src, encoding="utf-8")
shutil.copy(root / "web" / "native.js", out / "native.js")
print("web assets ready:", out)
