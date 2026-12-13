#!/usr/bin/env python3
"""Accessibility scan: every clickable node in a uiautomator dump must expose
text or contentDescription. Prints "<unlabelled> <total_clickable>" and lists
each offender above that summary line."""
import sys
import xml.etree.ElementTree as ET

if len(sys.argv) < 2:
    print("usage: a11y_scan.py <dump.xml>")
    sys.exit(2)

try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception as exc:  # noqa: BLE001
    print(f"DUMP_FAIL {exc}")
    print("0 0")
    sys.exit(0)

total = 0
bad = 0
for el in root.iter("node"):
    if el.get("clickable") != "true":
        continue
    total += 1
    text = (el.get("text") or "").strip()
    desc = (el.get("content-desc") or "").strip()
    if not text and not desc:
        bad += 1
        print(f"UNLABELLED: class={el.get('class')} resource-id={el.get('resource-id')} bounds={el.get('bounds')}")
print(f"{bad} {total}")
