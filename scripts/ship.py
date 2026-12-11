"""Ships what's committed: unit tests, a phone build, push to main, install on the S24. Run in the background (~5 min).

Stops before pushing on any test failure other than the ones Windows itself causes (file renames in tests).
"""
import re
import subprocess
import sys
from pathlib import Path

from pull_recordings import SERIAL

ROOT = Path(__file__).resolve().parent.parent
RESULTS = ROOT / "app/build/test-results/testDebugUnitTest"
APK = ROOT / "app/build/outputs/apk/debug"
WINDOWS_ONLY = ("This driver is configured to open a database named", "Unable to rename ")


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

    for old in RESULTS.glob("*.xml"):
        old.unlink()
    tests = run("gradlew", "testDebugUnitTest", "-q", check=False)
    failed, new = 0, []
    for xml in RESULTS.glob("*.xml"):
        text = xml.read_text(encoding="utf-8")
        for name, cls, message in re.findall(r'<testcase name="([^"]*)" classname="([^"]*)"[^>]*>\s*<(?:failure|error) message="([^"]*)', text):
            failed += 1
            if not any(w in message for w in WINDOWS_ONLY):
                new.append(f"{cls}: {name}: {message[:200]}")
        failed_here = len(re.findall(r"<(?:failure|error)[ >]", text))
        if failed_here != len(re.findall(r"<(?:failure|error) message=", text)):
            new.append(f"{xml.name}: a failure without a message")
    if new or (tests.returncode and not failed) or not any(RESULTS.glob("*.xml")):
        sys.exit("Stopped, nothing pushed:\n" + ("\n".join(new) or (tests.stdout + tests.stderr)[-3000:]))
    print(f"Tests fine ({failed} Windows-only failures)", flush=True)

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
