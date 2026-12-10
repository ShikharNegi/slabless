"""Copies the S24's debug pre-grade recordings to this PC as they're made (the phone keeps only the newest 12 videos).

    python scripts/pull_recordings.py [folder] [--once]

Leave it running while recording; Ctrl+C stops it. Nothing on the phone is changed. A file is copied once two looks
in a row see it unchanged (the app may still be writing it), and only counts as copied at its full size.
"""
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

SERIAL = "RZCX21DTYLP"  # the S24 Ultra, over USB or Wi-Fi; never the S26
REMOTE = "/sdcard/Android/data/app.slabless/files/debug-videos"
WAIT_S = 10
KEEP_FREE = 5 * 1024**3


def adb(*args, timeout=60):
    return subprocess.run(
        ["adb", *args], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=timeout, check=True,
    ).stdout


def parse(listing):
    """{name: (size, modified)} from `stat -c '%s %Y %n'`; anything else in the listing is skipped."""
    found = re.findall(r"^(\d+) (\d+) (scan_\w+\.\w+)\r?$", listing, re.M)
    return {name: (int(size), int(modified)) for size, modified, name in found}


def ready(now, before):
    """Files unchanged since the last look, oldest first: the phone deletes those first."""
    return sorted((n for n in now if now[n] == before.get(n)), key=lambda n: now[n][1])


def look(before, folder):
    devices = re.findall(r"^(\S*" + SERIAL + r"\S*)\tdevice\b", adb("devices"), re.M)
    if not devices:
        raise OSError("the S24 isn't connected")
    phone = devices[0]
    now = parse(adb("-s", phone, "shell", f"cd {REMOTE} && stat -c '%s %Y %n' *"))
    for name in ready(now, before):
        size, target = now[name][0], folder / name
        if target.exists() and target.stat().st_size == size:
            continue
        if shutil.disk_usage(folder).free - size < KEEP_FREE:
            raise OSError(f"less than 5 GB would be left on the drive: {name} not copied")
        part = folder / (name + ".part")
        adb("-s", phone, "pull", f"{REMOTE}/{name}", str(part), timeout=600)
        if part.stat().st_size != size:
            raise OSError(f"{name} didn't copy completely")
        part.replace(target)
        print(time.strftime("%H:%M:%S"), f"copied {name} ({size / 1e6:.1f} MB)", flush=True)
    return now


def self_check():
    listing = "5 100 scan_2_front.mp4\n7 90 scan_1_back_w0.jpg\r\nstat: '*': No such file\n5 1 ../scan_x.mp4\n"
    now = parse(listing)
    assert now == {"scan_2_front.mp4": (5, 100), "scan_1_back_w0.jpg": (7, 90)}
    assert ready(now, {}) == []
    assert ready(now, now) == ["scan_1_back_w0.jpg", "scan_2_front.mp4"]
    assert ready(now, {**now, "scan_2_front.mp4": (4, 100)}) == ["scan_1_back_w0.jpg"]


def main():
    self_check()
    args = [a for a in sys.argv[1:] if a != "--once"]
    folder = Path(args[0] if args else "F:/Slabless/recordings")
    folder.mkdir(parents=True, exist_ok=True)
    print(f"Copying the S24's recordings to {folder}", flush=True)
    seen, problem = {}, None
    if "--once" in sys.argv:
        look(look({}, folder), folder)
        return
    while True:
        try:
            seen = look(seen, folder)
            if problem:
                print("Working again", flush=True)
            problem = None
        except (OSError, subprocess.SubprocessError) as e:
            why = (getattr(e, "stderr", None) or str(e)).strip()
            if why != problem:
                print(time.strftime("%H:%M:%S"), "Waiting:", why, flush=True)
            problem = why
        time.sleep(WAIT_S)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        pass
