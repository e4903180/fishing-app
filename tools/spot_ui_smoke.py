"""Drives the fishing-spot screens over adb with the network off (see .github/workflows/spot-ui.yml).

Checks the two states that matter for safety: no data at all must read as "cannot judge", and a
cached forecast must show danger windows. The cached forecast is synthetic.
"""
import json, pathlib, re, subprocess, time
import xml.etree.ElementTree as ET

PKG = "io.github.e4903180.fishingapp.debug"
OUT = pathlib.Path("spot-screens")
OUT.mkdir(exist_ok=True)


def adb(*args, **kw):
    return subprocess.run(["adb", *args], check=True, capture_output=True, **kw).stdout


def texts():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    root = ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml"))
    return [(n.get("text"), n.get("bounds")) for n in root.iter("node") if n.get("text")]


def wait_for(needle, seconds=30):
    end = time.time() + seconds
    seen = []
    while time.time() < end:
        try:
            seen = texts()
        except (subprocess.CalledProcessError, ET.ParseError):
            seen = []
        for text, bounds in seen:
            if needle in text:
                return bounds
        time.sleep(1)
    shot("failed")
    raise SystemExit(f"did not find {needle!r}; on screen: {[t for t, _ in seen]}")


def on_screen(needle, seconds):
    end = time.time() + seconds
    while time.time() < end:
        try:
            if any(needle in t for t, _ in texts()):
                return True
        except (subprocess.CalledProcessError, ET.ParseError):
            pass
        time.sleep(1)
    return False


def tap(needle, then):
    """Taps, then waits for [then]. A slow emulator can drop a tap, so retries are allowed but printed."""
    for attempt in range(3):
        bounds = wait_for(needle)
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", bounds))
        adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
        if on_screen(then, 10):
            print(f"tap {needle}: ok on try {attempt + 1}", flush=True)
            return
        print(f"tap {needle} at {bounds}: no {then!r} yet", flush=True)
    wait_for(then, 1)


def shot(name):
    try:
        print(f"[{name}]", " / ".join(t for t, _ in texts()), flush=True)
    except (subprocess.CalledProcessError, ET.ParseError):
        print(f"[{name}] no text dump", flush=True)
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


def scroll(times=1):
    w, h = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size").decode())[-1])
    for _ in range(times):
        adb("shell", "input", "swipe", str(w // 2), str(h * 3 // 4), str(w // 2), str(h // 4), "400")
    time.sleep(1)


def synthetic_forecast():
    now = int(time.time())
    midnight = (now + 28800) // 86400 * 86400 - 28800
    hours = []
    for i in range(72):
        rough = 20 <= i < 44
        hours.append({
            "time": midnight + i * 3600, "waveHeightM": 2.6 if rough else 0.7, "waveDirectionDeg": 45.0,
            "wavePeriodS": 9.0 if rough else 5.5, "seaLevelM": [0.0, 0.2, 0.3, 0.2, 0.0, -0.2][i % 6],
            "airTempC": 18.0, "rainMm": 0.0, "rainProbability": 20.0, "weatherCode": 3, "visibilityM": 20000.0,
            "windMs": 9.0, "windDirectionDeg": 40.0, "gustMs": 12.0})
    sun = [{"epochDay": (midnight + 28800) // 86400 + d, "sunrise": midnight + d * 86400 + 6 * 3600 + 2400,
            "sunset": midnight + d * 86400 + 17 * 3600 + 900} for d in range(3)]
    return json.dumps({"fetchedAt": now, "hours": hours, "sun": sun})


apk = next(pathlib.Path("androidApp/build/outputs/apk/debug").glob("*.apk"))
adb("install", "-r", str(apk))
adb("shell", "cmd", "connectivity", "airplane-mode", "enable")
time.sleep(3)
adb("shell", "am", "start", "-W", "-n", f"{PKG}/fishapp.android.MainActivity")
tap("北部釣點", then="永安漁港")
shot("1-list")
tap("東北角", then="鼻頭角")
shot("2-northeast")

tap("深澳漁港", then="沒有拿到預報")
shot("3-no-data-top")
scroll()
wait_for("無法判斷")
shot("4-no-data-days")
adb("shell", "input", "keyevent", "BACK")

adb("shell", f"run-as {PKG} mkdir -p cache/spots")
adb("shell", f"run-as {PKG} sh -c 'cat > cache/spots/bitou_25.128_121.923.json'", input=synthetic_forecast().encode())
tap("鼻頭角", then="預報抓取時間")
shot("5-forecast-top")
scroll()
wait_for("不要去")
shot("6-forecast-days")
scroll(4)
shot("7-bottom")
print("ok", sorted(p.name for p in OUT.iterdir()))
