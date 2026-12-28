#!/usr/bin/env python3
"""Download Voice.zip from Picofile with real browser automation (Playwright).

Per Issue #7 H: the ZIP download must happen via Playwright from the
Picofile page/link. This script opens the interstitial page, clicks the
real download button, captures the browser download and verifies the file.
Exit codes: 0 = downloaded and verified; 1 = download failed.
"""
import sys
import time
import zipfile
from pathlib import Path

from playwright.sync_api import sync_playwright

URL = "https://www.picofile.com/f/r7TPo6thcb/Voice.zip"
OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "/tmp/Voice.zip")
ATTEMPTS = 3


def main() -> int:
    OUT.parent.mkdir(parents=True, exist_ok=True)
    partial = OUT.with_suffix(OUT.suffix + ".part")
    with sync_playwright() as pw:
        browser = pw.chromium.launch(headless=True)
        context = browser.new_context(accept_downloads=True, user_agent=(
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
            "(KHTML, like Gecko) Chrome/126.0 Safari/537.36"
        ))
        for attempt in range(1, ATTEMPTS + 1):
            page = context.new_page()
            try:
                page.goto(URL, timeout=45_000, wait_until="domcontentloaded")
                # The download button is the wide indigo button on the interstitial
                button = page.locator("button.bg-indigo-600").first
                button.wait_for(state="visible", timeout=30_000)
                with page.expect_download(timeout=180_000) as download_info:
                    button.click()
                download = download_info.value
                download.save_as(str(partial))
                size = partial.stat().st_size
                if size <= 0:
                    print(f"attempt {attempt}: empty download ({size} bytes)")
                    partial.unlink(missing_ok=True)
                    continue
                # Verify it is a real ZIP with entries
                with zipfile.ZipFile(partial) as zf:
                    names = zf.namelist()
                    bad = zf.testzip()
                if bad is not None:
                    print(f"attempt {attempt}: corrupt entry {bad}")
                    partial.unlink(missing_ok=True)
                    continue
                partial.replace(OUT)
                print(f"OK: {OUT} bytes={size} entries={len(names)}")
                browser.close()
                return 0
            except Exception as exc:  # noqa: BLE001
                print(f"attempt {attempt}: {type(exc).__name__}: {str(exc)[:200]}")
                partial.unlink(missing_ok=True)
            finally:
                page.close()
            time.sleep(5 * attempt)
        browser.close()
    print("FAILED: all download attempts exhausted")
    return 1


if __name__ == "__main__":
    sys.exit(main())
