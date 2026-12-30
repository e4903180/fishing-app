"""Install the release APK on a running emulator and walk through the main flow.

    python3 tools/smoke/smoke_test.py --apk app-release.apk --out screenshots [--upload]

Checks: the app starts, About shows the licence list, nothing is uploaded before the user agrees, and
(with --upload) a photo goes to the backend, the result is shown and survives rotation, and a backend
error can be retried. The backend here is a stub that always
returns contract/analyze-response.sample.json, so this tests the app, not recognition accuracy.
"""
import argparse
import re
import subprocess
import sys
import threading
import time
import xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "io.github.e4903180.fishingapp"
PORT = 8000
uploads: list[int] = []
fail_next = threading.Event()  # the stub answers the next upload with an error


class StubBackend(BaseHTTPRequestHandler):
    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"]))
        ok = self.path == "/analyze" and body[:2] == b"\xff\xd8"  # JPEG
        uploads.append(len(body))
        if fail_next.is_set():
            fail_next.clear()
            status, answer = 503, '{"detail":"stub failure"}'.encode()
        elif ok:
            status, answer = 200, (ROOT / "contract/analyze-response.sample.json").read_bytes()
        else:
            status, answer = 400, b"{}"
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(answer)))
        self.end_headers()
        self.wfile.write(answer)

    def log_message(self, *args):
        pass


def adb(*args, check=True) -> str:
    r = subprocess.run(["adb", *args], capture_output=True, timeout=180)
    if check and r.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)}: {r.stdout.decode()} {r.stderr.decode()}")
    return r.stdout.decode("utf-8", "replace")


def nodes() -> list[dict]:
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
    text = adb("shell", "cat", "/sdcard/ui.xml", check=False)
    try:
        return [n.attrib for n in ET.fromstring(text[text.index("<?xml"):]).iter("node")]
    except (ValueError, ET.ParseError):
        return []


def find(text: str, timeout: float = 40) -> dict:
    """Wait until a node contains [text] in its text or description."""
    end, seen = time.time() + timeout, []
    while time.time() < end:
        seen = nodes()
        # A slow emulator can show "System UI isn't responding" on top of everything.
        wait = next((n for n in seen if n.get("text") == "Wait"), None)
        if wait:
            tap(wait)
        for n in seen:
            if text in n.get("text", "") or text in n.get("content-desc", ""):
                return n
        time.sleep(1)
    raise AssertionError(f"'{text}' not on screen. Visible: {[n.get('text') or n.get('content-desc') for n in seen if n.get('text') or n.get('content-desc')]}")


def tap(node: dict):
    x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node["bounds"]))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(1.5)


def scroll_to(text: str, swipes: int = 15) -> dict:
    for _ in range(swipes):
        try:
            return find(text, timeout=2)
        except AssertionError:
            adb("shell", "input", "swipe", "500", "1500", "500", "600", "300")
    return find(text, timeout=5)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--apk", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--upload", action="store_true", help="also pick a photo and check the result (system photo picker)")
    a = ap.parse_args()
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)

    def shot(name: str):
        with open(out / f"{name}.png", "wb") as f:
            subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, check=True, timeout=60)

    server = HTTPServer(("0.0.0.0", PORT), StubBackend)
    threading.Thread(target=server.serve_forever, daemon=True).start()

    adb("install", "-r", a.apk)
    adb("push", str(ROOT / "tools/smoke/sample-catch.jpg"), "/sdcard/Pictures/sample-catch.jpg")
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
        "-d", "file:///sdcard/Pictures/sample-catch.jpg", check=False)
    adb("logcat", "-c", check=False)

    try:
        adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/fishapp.android.MainActivity")
        find("拍一張漁獲照片")
        shot("1-home")

        tap(find("關於"))
        find("隱私權")
        shot("2-about")
        scroll_to("org.jetbrains.kotlinx:kotlinx-serialization-json")
        shot("3-licences")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")

        # The emulator reaches this machine at 10.0.2.2.
        field = find("http://192.168.1.10:8000")
        tap(field)
        adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
        adb("shell", "input", "keyevent", *["KEYCODE_DEL"] * 30)
        adb("shell", "input", "text", f"http://10.0.2.2:{PORT}")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")  # hide the keyboard
        find(f"http://10.0.2.2:{PORT}")

        tap(find("從相簿選"))
        find("照片會上傳")
        shot("4-consent")
        tap(find("不同意"))
        find("拍一張漁獲照片")
        tap(find("從相簿選"))
        find("照片會上傳")  # declining must not count as consent
        assert not uploads, "a photo was sent before the user agreed"
        tap(find("同意並繼續"))

        if a.upload:
            time.sleep(4)
            shot("5-picker")
            tap(find("Photo taken"))
            find("條石鯛", timeout=60)
            assert uploads, "the result appeared without an upload"
            shot("6-result")
            print(f"uploaded {uploads[-1]} bytes")

            # Rotating recreates the activity: the result must survive without another upload.
            count = len(uploads)
            adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
            for rotation in ("1", "0"):
                adb("shell", "settings", "put", "system", "user_rotation", rotation)
                time.sleep(4)
            find("條石鯛")
            assert len(uploads) == count, "rotating sent the photo again"
            shot("7-after-rotation")

            # A backend failure shows its own message and can be retried with the same photo.
            fail_next.set()
            tap(find("從相簿選"))
            time.sleep(4)
            tap(find("Photo taken"))
            find("stub failure", timeout=60)
            shot("8-backend-error")
            tap(find("再試一次"))
            find("條石鯛", timeout=60)
            assert len(uploads) == count + 2
    except Exception:
        shot("failure")
        print(adb("logcat", "-d", "-t", "300", "AndroidRuntime:E", "*:W", check=False)[-6000:])
        raise

    crash = adb("logcat", "-d", "-b", "crash", check=False)
    if PACKAGE in crash:
        sys.exit(f"crash found:\n{crash}")
    print("smoke test passed")


if __name__ == "__main__":
    main()
