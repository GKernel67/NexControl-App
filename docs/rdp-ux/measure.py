"""
Repeatable RDP session smoothness measurements on an Android device/emulator via adb.

Prerequisites: the NexControl debug build is in an RDP session with a terminal window open on the
remote desktop (positions below match a 1280x2856 portrait screen with the default "fit device"
desktop), and the remote host can be read back for the typing check (here: the local xrdp
container `nex-xrdp`).

    python docs/rdp-ux/measure.py drag   <x1> <y1> <x2> <y2>   # window drag: frame times + RdpStats
    python docs/rdp-ux/measure.py cursor <x1> <y1> <x2> <y2>   # trackpad-mode cursor sweep
    python docs/rdp-ux/measure.py type   [<tapx> <tapy>]        # 200-char typing accuracy (injected keys)
    python docs/rdp-ux/measure.py gboard                        # tapping Gboard's keys, incl. backspace
    python docs/rdp-ux/measure.py rotate <n>                    # rotations without reconnecting

Metrics:
  * gfxinfo frame-time percentiles and janky-frame share of the app's UI rendering during the gesture
    (since the SurfaceView renderer the desktop is no longer drawn by the UI, so this shows UI overhead only)
  * desktop layer (SurfaceView, when present): frames SurfaceFlinger actually presented, from
    `dumpsys SurfaceFlinger --latency` — the displayed frame rate of the remote desktop and local cursor
  * RdpStats (debug log, tag RdpStats): FreeRDP screen updates per second and input -> first screen update
    latency; since the SurfaceView renderer also frames drawn, input -> drawn frame, and draw time
"""
import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("ADB", os.path.expandvars(r"%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"))
PKG = "com.nexcontrol.android"
PARAGRAPH = (
    "The quick brown fox jumps over the lazy dog 0123456789. Pack my box with five dozen liquor jugs, "
    "now. Sphinx of black quartz, judge my vow 42. How vexingly quick daft zebras jump - fast typing test ok."
)[:200]
assert len(PARAGRAPH) == 200

# Gboard key centres (1280x2856 portrait, extra-keys bar shown above the keyboard): taps on the real
# soft keyboard go through Gboard's InputConnection path instead of injected key events.
GBOARD_ROWS = {
    2118: "qwertyuiop",
    2281: "asdfghjkl",
    2441: "zxcvbnm",
}
GBOARD_X = {
    "qwertyuiop": [69, 194, 322, 448, 576, 701, 829, 957, 1084, 1211],
    "asdfghjkl": [133, 259, 385, 511, 639, 765, 894, 1020, 1147],
    "zxcvbnm": [259, 385, 511, 639, 765, 894, 1020],
}
GBOARD_SPACE = (639, 2605)
GBOARD_BACKSPACE = (1177, 2441)
GBOARD_ENTER = (1180, 2605)
GBOARD_PHRASE = "the quick brown fox jumps over the lazy dog"


def adb(*args, check=True):
    out = subprocess.run([ADB, *args], capture_output=True, text=True, encoding="utf-8", errors="replace")
    if check and out.returncode != 0:
        raise SystemExit(out.stderr)
    return out.stdout


def gfx_reset():
    adb("shell", "dumpsys", "gfxinfo", PKG, "reset")


def gfx():
    out = adb("shell", "dumpsys", "gfxinfo", PKG)

    def grab(pattern):
        m = re.search(pattern, out)
        return m.group(1) if m else None

    return {
        "frames": grab(r"Total frames rendered: (\d+)"),
        "janky": grab(r"Janky frames: ([\d]+ \([\d.]+%\))"),
        "p50_ms": grab(r"50th percentile: (\d+)ms"),
        "p90_ms": grab(r"90th percentile: (\d+)ms"),
        "p99_ms": grab(r"99th percentile: (\d+)ms"),
        "gpu_p50_ms": grab(r"50th gpu percentile: (\d+)ms"),
        "gpu_p90_ms": grab(r"90th gpu percentile: (\d+)ms"),
        "slow_ui": grab(r"Number Slow UI thread: (\d+)"),
        "slow_draw": grab(r"Number Slow issue draw commands: (\d+)"),
    }


def rdp_stats():
    lines = adb("logcat", "-d", "-s", "Nex/RdpStats:I").splitlines()
    fps, p50, p90, shown, to_display, draw_ms = [], [], [], [], [], []
    for line in lines:
        m = re.search(r"fps=(\d+) inputLatencyP50=(\w+) p90=(\w+)", line)
        if not m:
            continue
        fps.append(int(m.group(1)))
        if m.group(2) != "null":
            p50.append(int(m.group(2)))
        if m.group(3) != "null":
            p90.append(int(m.group(3)))
        # Since the TextureView renderer: frames actually shown, input -> first shown frame, copy cost.
        d = re.search(r"displayed=(\d+) inputToDisplay=(\w+) drawMs=([\w.]+)", line)
        if d:
            shown.append(int(d.group(1)))
            if d.group(2) != "null":
                to_display.append(int(d.group(2)))
            if d.group(3) != "null":
                draw_ms.append(float(d.group(3)))
    active = [f for f in fps if f > 0]
    shown_active = [f for f in shown if f > 0]
    return {
        "update_fps_max": max(fps) if fps else None,
        "update_fps_avg_active": round(sum(active) / len(active), 1) if active else None,
        "input_to_update_p50_ms": sorted(p50)[len(p50) // 2] if p50 else None,
        "input_to_update_p90_ms": max(p90) if p90 else None,
        "shown_fps_max": max(shown) if shown else None,
        "shown_fps_avg_active": round(sum(shown_active) / len(shown_active), 1) if shown_active else None,
        "input_to_display_p50_ms": sorted(to_display)[len(to_display) // 2] if to_display else None,
        "draw_ms_avg": round(sum(draw_ms) / len(draw_ms), 2) if draw_ms else None,
    }


def app_cpu_during(action):
    """Runs [action] while sampling the app's CPU use with top (percent of one core, averaged)."""
    pid = adb("shell", "pidof", PKG).strip()
    sampler = subprocess.Popen([ADB, "shell", "top", "-b", "-d", "1", "-n", "4", "-p", pid, "-o", "%CPU"],
                               stdout=subprocess.PIPE, text=True, encoding="utf-8", errors="replace")
    action()
    out, _ = sampler.communicate(timeout=30)
    values = [float(v) for v in re.findall(r"^\s*([\d.]+)\s*$", out, re.M)]
    return round(sum(values) / len(values), 1) if values else None


def desktop_layer():
    """The session's SurfaceView layer as SurfaceFlinger names it, or None (older builds draw in the UI)."""
    for line in adb("shell", "dumpsys", "SurfaceFlinger", "--list").splitlines():
        m = re.search(r"\{(\w+ SurfaceView\[" + re.escape(PKG) + r"/[^\]]+\]\(BLAST\)#\d+)", line)
        if m:
            return m.group(1)
    return None


def layer_frames(layer):
    """Present times (ns) SurfaceFlinger recorded for [layer] since the last --latency-clear."""
    out = adb("shell", "dumpsys", "SurfaceFlinger", "--latency", f"'{layer}'").split()
    rows = [(int(out[i]), int(out[i + 1]), int(out[i + 2])) for i in range(1, len(out) - 2, 3)]
    return int(out[0]), sorted(r[1] for r in rows if 0 < r[1] < 2 ** 62)


def layer_stats(refresh_ns, present):
    if len(present) < 2:
        return {"frames": len(present)}
    span = (present[-1] - present[0]) / 1e9
    gaps = sorted((b - a) / 1e6 for a, b in zip(present, present[1:]))
    return {
        "frames": len(present),
        "fps": round((len(present) - 1) / span, 1),
        "gap_p50_ms": round(gaps[len(gaps) // 2], 1),
        "gap_p90_ms": round(gaps[int(len(gaps) * 0.9)], 1),
        "gaps_over_1.5_refresh": sum(1 for g in gaps if g > refresh_ns / 1e6 * 1.5),
    }


def gesture(x1, y1, x2, y2, ms=3000):
    adb("logcat", "-c")
    gfx_reset()
    layer = desktop_layer()
    if layer:
        adb("shell", "dumpsys", "SurfaceFlinger", "--latency-clear", f"'{layer}'")
    cpu = app_cpu_during(lambda: adb("shell", "input", "swipe", str(x1), str(y1), str(x2), str(y2), str(ms)))
    # SurfaceFlinger keeps only the newest ~60 frames per layer: read them right after the gesture.
    desktop = layer_stats(*layer_frames(layer)) if layer else None
    time.sleep(2.5)
    return {"gfx": gfx(), "desktop_layer": desktop, "rdp": rdp_stats(), "app_cpu_pct": cpu}


def end_cat():
    """Ends the remote `cat` from the server side, so a lost Ctrl+D cannot spill into the next run."""
    subprocess.run(["docker", "exec", "nex-xrdp", "pkill", "-x", "cat"], capture_output=True)
    time.sleep(1)


def typing(tap_x=-1, tap_y=-1):
    end_cat()
    if tap_x >= 0:  # focus the remote terminal first (skip when it already has focus)
        adb("shell", "input", "tap", str(tap_x), str(tap_y))
        time.sleep(1)
    send_text("cat > /tmp/typed.txt")
    adb("shell", "input", "keyevent", "66")
    time.sleep(1)
    start = time.time()
    for i in range(0, len(PARAGRAPH), 50):
        send_text(PARAGRAPH[i:i + 50])
    typed_s = time.time() - start
    adb("shell", "input", "keyevent", "66")
    time.sleep(1)
    time.sleep(1)
    end_cat()
    got = subprocess.run(["docker", "exec", "nex-xrdp", "cat", "/tmp/typed.txt"], capture_output=True, text=True).stdout.rstrip("\n")
    return {
        "expected_chars": len(PARAGRAPH),
        "received_chars": len(got),
        "exact": got == PARAGRAPH,
        "edit_distance": levenshtein(got, PARAGRAPH),
        "typing_seconds": round(typed_s, 1),
        "received": got,
    }


def gboard_key(c):
    if c == " ":
        return GBOARD_SPACE
    for y, row in GBOARD_ROWS.items():
        if c in row:
            return GBOARD_X[row][row.index(c)], y
    raise ValueError(c)


def gboard():
    """Types GBOARD_PHRASE (plus a typo fixed with backspace) by tapping Gboard's keys."""
    end_cat()
    send_text("cat > /tmp/gboard.txt")
    adb("shell", "input", "keyevent", "66")
    time.sleep(1)
    taps = [gboard_key(c) for c in "the quick brown fox jumps oveer"] + [GBOARD_BACKSPACE, GBOARD_BACKSPACE]
    taps += [gboard_key(c) for c in "r the lazy dog"]
    script = "; ".join(f"input tap {x} {y}" for x, y in taps)
    start = time.time()
    adb("shell", script)
    typed_s = time.time() - start
    adb("shell", "input", "tap", str(GBOARD_ENTER[0]), str(GBOARD_ENTER[1]))
    time.sleep(1)
    time.sleep(1)
    end_cat()
    got = subprocess.run(["docker", "exec", "nex-xrdp", "cat", "/tmp/gboard.txt"], capture_output=True, text=True).stdout.rstrip("\n")
    return {
        "expected": GBOARD_PHRASE,
        "received": got,
        "exact": got == GBOARD_PHRASE,
        "edit_distance": levenshtein(got, GBOARD_PHRASE),
        "taps": len(taps),
        "typing_seconds": round(typed_s, 1),
    }


def send_text(text):
    # adb joins the arguments into a device shell command: quote so '>' and ',' arrive literally.
    adb("shell", "input", "text", "'" + text.replace(" ", "%s") + "'")


def levenshtein(a, b):
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1]


def rotate(n):
    adb("logcat", "-c")
    adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
    for i in range(n):
        adb("shell", "settings", "put", "system", "user_rotation", "1" if i % 2 == 0 else "0")
        time.sleep(3)
    adb("shell", "settings", "put", "system", "user_rotation", "0")
    time.sleep(3)
    log = adb("logcat", "-d", "-s", "Nex/RdpSession:*")
    return {
        "rotations": n,
        # A new connection started by the app (the session was torn down).
        "reconnects": log.count("Connecting to"),
        # FreeRDP's in-session auto-reconnect (same session, reconnect cookie), e.g. a server that drops on resize.
        "auto_reconnects": log.count("auto-reconnect attempt"),
        "resize_requests": log.count("Desktop resize to"),
    }


if __name__ == "__main__":
    cmd, *args = sys.argv[1:]
    nums = [int(a) for a in args]
    if cmd in ("drag", "cursor"):
        result = gesture(*nums)
    elif cmd == "type":
        result = typing(*nums)
    elif cmd == "gboard":
        result = gboard()
    elif cmd == "rotate":
        result = rotate(*nums)
    else:
        raise SystemExit(__doc__)
    print(result)
