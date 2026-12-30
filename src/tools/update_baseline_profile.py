"""Refreshes app/src/main/baseline-prof.txt from what ART recorded on a phone running Pilot.

Use a lite or debug build (not obfuscated, so the rules carry the source names R8 rewrites for release) and use
the app for a while first: list, open and switch sessions, scroll, send a message. Then:

    python tools/update_baseline_profile.py                 # default adb device
    python tools/update_baseline_profile.py --adb "adb -s 127.0.0.1:25555"

Release builds merge the file into assets/dexopt/baseline.prof, so the code used most is compiled ahead of time
on install instead of interpreted and JIT-compiled on every fresh start. Only Pilot's own rules are kept by default:
the libraries (Compose, OkHttp, kotlinx) ship their own profiles, which AGP merges too, and on the device the full
dump (3.6 MB) measured no faster than those (cold start ~124 vs ~126 ms, list scroll p90 8 ms either way).
"""
import argparse
import os
import shlex
import subprocess
import sys

PACKAGE = "io.github.rinceyuan.pilot"
# Boot classpath classes live in the platform, not in the app's dex: rules for them only make R8 warn.
BOOT_PREFIXES = (
    "android/", "java/", "javax/", "dalvik/", "sun/", "libcore/", "com/android/", "org/json/", "org/xml/",
    "org/w3c/", "org/apache/http/", "jdk/",
)
APP_PREFIX = "io/github/rinceyuan/pilot/"
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "baseline-prof.txt")


def class_of(rule: str) -> str:
    """The class descriptor of a rule: `HSPLa/b/C;->m()V` and `La/b/C;` both give `a/b/C`."""
    i = rule.find("L")
    end = rule.find(";", i)
    return rule[i + 1:end] if i >= 0 and end > i else ""


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--adb", default="adb", help='adb command, e.g. "adb -s SERIAL"')
    ap.add_argument("--all", action="store_true", help="keep library rules too, not only Pilot's")
    args = ap.parse_args()
    adb = shlex.split(args.adb)
    subprocess.run(adb + ["shell", "pm", "dump-profiles", "--dump-classes-and-methods", PACKAGE], check=True)
    dump = subprocess.run(
        adb + ["shell", "cat", f"/data/misc/profman/{PACKAGE}-primary.prof.txt"],
        check=True, capture_output=True, text=True, encoding="utf-8",
    ).stdout
    rules = sorted({
        line.strip() for line in dump.splitlines()
        if line.strip() and class_of(line) and not class_of(line).startswith(BOOT_PREFIXES)
        and (args.all or class_of(line).startswith(APP_PREFIX))
    })
    if not any("io/github/rinceyuan/pilot/" in r for r in rules):
        print("No Pilot rules in the dump: use the app first (and a lite/debug build).", file=sys.stderr)
        return 1
    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(rules) + "\n")
    print(f"{len(rules)} rules ({sum('io/github/rinceyuan/pilot/' in r for r in rules)} Pilot) -> {os.path.normpath(OUT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
