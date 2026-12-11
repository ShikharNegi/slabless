"""Ships what's committed: unit tests, a phone build, push to main, install on the S24. Run in the background (~5 min).

Stops before pushing if any test fails.
"""
import re
import subprocess
import sys
from pathlib import Path

from pull_recordings import SERIAL

ROOT = Path(__file__).resolve().parent.parent
APK = ROOT / "app/build/outputs/apk/debug"


def run(*args, check=True):
    print("$", " ".join(args), flush=True)
    if args[0] == "gradlew":
        args = (str(ROOT / "gradlew.bat"), *args[1:])
    done = subprocess.run(args, cwd=ROOT, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if check and done.returncode:
        sys.exit(f"Stopped:\n{(done.stdout + done.stderr)[-3000:]}")
    return done


def main():
    if run("git", "status", "--porcelain").stdout.strip():
        sys.exit("Stopped: commit (or remove) the changes first.")
    run("git", "fetch", "-q", "origin")
    run("git", "merge-base", "--is-ancestor", "origin/main", "HEAD")  # else the push would be refused

    run("gradlew", "testDebugUnitTest", "-q")
    run("gradlew", "assembleDebug", "-PphoneOnly", "-q")
    branch = run("git", "branch", "--show-current").stdout.strip()
    run("git", "push", "-q", "origin", "HEAD:main", f"HEAD:{branch}")
    print("Pushed", run("git", "log", "-1", "--oneline").stdout.strip(), flush=True)

    phones = re.findall(r"^(\S*" + SERIAL + r"\S*)\tdevice\b", run("adb", "devices").stdout, re.M)
    if not phones:
        sys.exit("Pushed, but not installed: the S24 isn't connected.")
    apks = list(APK.glob("*.apk"))
    if len(apks) != 1:
        sys.exit(f"Pushed, but not installed: expected one APK, found {[a.name for a in apks]}")
    run("adb", "-s", phones[0], "install", "-r", str(apks[0]))
    print("Installed on the S24")


if __name__ == "__main__":
    main()
