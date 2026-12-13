#!/usr/bin/env python3
"""QA helper: locate nodes in the current UI via uiautomator dump and tap them.

Usage:
  ui_tap.py tap  <regex> [--text|--desc]     tap center of first matching node
  ui_tap.py has  <regex> [--text|--desc]     exit 0 if a match is visible
  ui_tap.py wait <regex> [seconds] [--text|--desc]   poll until visible
  ui_tap.py waitgone <regex> [seconds] [--text|--desc]  poll until NOT visible
  ui_tap.py bounds <regex> [--text|--desc]   print bounds of first match
  ui_tap.py dumptree                         print every node (text/desc/bounds)
Exit codes: 0 ok / 1 no match / 2 dump failure.
"""
import re
import sys
import time
import subprocess
import xml.etree.ElementTree as ET

ADB = "adb"
DUMP_PATH = "/sdcard/qa_ui.xml"
LOCAL = "/tmp/qa_ui.xml"


def sh(*args):
    return subprocess.run([ADB, *args], capture_output=True, text=True)


def dump():
    for attempt in range(5):
        r = sh("shell", "uiautomator", "dump", DUMP_PATH)
        if "dumped" in (r.stdout + r.stderr).lower() or r.returncode == 0:
            p = sh("pull", DUMP_PATH, LOCAL)
            if p.returncode == 0:
                try:
                    return ET.parse(LOCAL).getroot()
                except ET.ParseError:
                    pass
        time.sleep(1.5)
    return None


def center(bounds):
    m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", bounds)
    x1, y1, x2, y2 = map(int, m.groups())
    return (x1 + x2) // 2, (y1 + y2) // 2


def find(root, pattern, attr="any"):
    rx = re.compile(pattern)
    best = None
    for el in root.iter("node"):
        cands = []
        if attr in ("any", "text"):
            cands.append(el.get("text", ""))
        if attr in ("any", "desc"):
            cands.append(el.get("content-desc", ""))
        for c in cands:
            if c and rx.search(c):
                score = 0 if el.get("clickable") == "true" else 1
                if best is None or score < best[0]:
                    best = (score, el)
                break
    return best[1] if best else None


def main():
    argv = sys.argv[1:]
    if not argv:
        print("no command")
        return 2
    cmd = argv[0]
    attr = "desc" if "--desc" in argv else ("text" if "--text" in argv else "any")
    if cmd == "dumptree":
        root = dump()
        if root is None:
            print("DUMP_FAIL")
            return 2
        for el in root.iter("node"):
            text = (el.get("text") or "").strip()
            desc = (el.get("content-desc") or "").strip()
            if not text and not desc:
                continue
            print(
                f"text={text!r} desc={desc!r} clickable={el.get('clickable')} "
                f"class={el.get('class')} bounds={el.get('bounds')}"
            )
        return 0
    pattern = argv[1]
    if cmd == "wait":
        timeout = 15
        for a in argv[2:]:
            if a.isdigit():
                timeout = int(a)
        for _ in range(timeout):
            root = dump()
            if root is None:
                print("DUMP_FAIL")
                return 2
            if find(root, pattern, attr) is not None:
                print(f"WAIT_OK '{pattern}'")
                return 0
            time.sleep(1)
        print(f"WAIT_TIMEOUT '{pattern}'")
        return 1
    if cmd == "count":
        rxc = re.compile(pattern)
        root = dump()
        if root is None:
            print("DUMP_FAIL")
            return 2
        n = 0
        for el in root.iter("node"):
            cands = []
            if attr in ("any", "text"):
                cands.append(el.get("text", ""))
            if attr in ("any", "desc"):
                cands.append(el.get("content-desc", ""))
            if any(c and rxc.search(c) for c in cands):
                n += 1
        print(f"COUNT {n}")
        return 0
    if cmd == "waitgone":
        timeout = 15
        for a in argv[2:]:
            if a.isdigit():
                timeout = int(a)
        for _ in range(timeout):
            root = dump()
            if root is None:
                print("DUMP_FAIL")
                return 2
            if find(root, pattern, attr) is None:
                print(f"WAITGONE_OK '{pattern}'")
                return 0
            time.sleep(1)
        print(f"WAITGONE_TIMEOUT '{pattern}'")
        return 1
    root = dump()
    if root is None:
        print("DUMP_FAIL")
        return 2
    el = find(root, pattern, attr)
    if el is None:
        print(f"NOMATCH '{pattern}' attr={attr}")
        return 1
    if cmd == "tap":
        x, y = center(el.get("bounds"))
        print(f"TAP '{pattern}' @ {x},{y}")
        sh("shell", "input", "tap", str(x), str(y))
        return 0
    if cmd == "has":
        print(f"HAS '{pattern}'")
        return 0
    if cmd == "bounds":
        print(el.get("bounds"))
        return 0
    print("unknown cmd")
    return 2


if __name__ == "__main__":
    sys.exit(main())
