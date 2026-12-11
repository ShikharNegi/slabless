"""Claude Code hook (PreToolUse): test builds are installed on the S24 only, and nothing is uninstalled.

The S26 gets its builds from Google Play; a test build there (or an uninstall on either phone) would lose the app's data.
Reads the tool call as JSON on stdin; exit 2 blocks it, with the reason on stderr. Self-check: --test.
shortcut: looks at the command's text, so adb hidden in a variable or a script isn't seen; widen when one gets through.
"""
import json
import re
import sys

S24 = "RZCX21DTYLP"
ADB = re.compile(
    r"""(?:^|[;&|(`{\n]|\b(?:do|then|else|xargs)\s|\btimeout\s+\S+\s|\b\w+=\S*\s)\s*"""
    r"""["']?(?:[^\s"';&|]*[/\\])?adb(?:\.exe)?["']?\s+([^;&|\n]*)""",
    re.IGNORECASE,
)
GRADLE = re.compile(r"gradlew?(?:\.bat)?\b[^;&|\n]*\s:?(?:\w+:)*(?:(?:un)?install[A-Z]\w*|connected\w*)")


def problem(command):
    if GRADLE.search(command):
        return "Gradle's install, uninstall and connected tasks reach every connected phone."
    for args in ADB.findall(command):
        if re.search(r"\buninstall\b|\bpm\s+clear\b", args):
            return "Uninstalling or clearing the app deletes its data."
        if re.search(r"(?<!pm )\binstall(?:-\w+)*\b|\bpm\s+install\b", args) and not re.search(r"-s\s*[\"']?[^\s\"']*" + S24, args):
            return "Test builds go on the S24 only, never on the S26 (it gets Play builds)."
    return None


def test():
    s24 = f"adb -s adb-{S24}-pseP6c._adb-tls-connect._tcp install -r app.apk"
    for ok in (s24, "cd x && " + s24, "adb devices", "git commit -m 'docs: adb install'", "grep -rn install .", "./gradlew assembleDebug",
               f"adb -s {S24} shell run-as app.slabless ls", "pip install x"):
        assert problem(ok) is None, ok
    for bad in ("adb install a.apk", "adb -s adb-R5GYC36S8AB-x._tcp install -r a.apk", "cd x; adb -d install a.apk", "timeout 60 adb install a",
                '& "C:\\sdk\\adb.exe" -s R5GYC36S8AB install-multiple a', "./gradlew installDebug", "gradlew.bat :app:installDebug -q",
                "./gradlew connectedAndroidTest", f"adb -s {S24} uninstall app.slabless", f"adb -s {S24} shell pm clear app.slabless",
                "adb -s $A install a.apk", s24 + "\nadb install b.apk", "MSYS_NO_PATHCONV=1 adb install a"):
        assert problem(bad), bad


if __name__ == "__main__":
    if "--test" in sys.argv:
        test()
    else:
        reason = problem(json.load(sys.stdin).get("tool_input", {}).get("command", ""))
        if reason:
            print(f"Blocked: {reason} Use `python scripts/ship.py` in D:/Slabless-ui, or adb -s with the S24's own serial written out.", file=sys.stderr)
            sys.exit(2)
