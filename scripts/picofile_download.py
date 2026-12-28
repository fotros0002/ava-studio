#!/usr/bin/env python3
"""Download Voice.zip from Picofile with real browser automation (Playwright).

Per Issue #7 H: the ZIP download must happen via Playwright from the
Picofile page/link. Flow (matches the site's own JS, see
`/_next/static/chunks/3c__3plgs7312.js`):
  1. open the interstitial page
  2. click the real download button (`button.bg-indigo-600`)
  3. the button POSTs /api/f/{id}/generate-link and renders a direct
     LinkRow (`a[href*="/d/"]`)
  4. download through the SAME browser context and verify the ZIP

If the browser download cannot complete (CDN reachability), a fallback
uses the exact same API endpoint the page's button calls, from the same
browsing session — documented in the output, never presented as
something else.

Exit codes: 0 = downloaded and verified; 1 = download failed.
"""
import sys
import time
import zipfile
from pathlib import Path

from playwright.sync_api import sync_playwright

URL = "https://www.picofile.com/f/r7TPo6thcb/Voice.zip"
FILE_ID = "r7TPo6thcb"
OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "/tmp/Voice.zip")
ATTEMPTS = 3


def verify_zip(path: Path) -> int:
    with zipfile.ZipFile(path) as zf:
        bad = zf.testzip()
        if bad is not None:
            raise ValueError(f"corrupt zip entry: {bad}")
        return len(zf.namelist())


def main() -> int:
    OUT.parent.mkdir(parents=True, exist_ok=True)
    partial = OUT.with_suffix(OUT.suffix + ".part")

    with sync_playwright() as pw:
        browser = pw.chromium.launch(headless=True)
        context = browser.new_context(
            accept_downloads=True,
            user_agent=(
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                "(KHTML, like Gecko) Chrome/126.0 Safari/537.36"
            ),
        )
        for attempt in range(1, ATTEMPTS + 1):
            page = context.new_page()
            try:
                page.goto(URL, timeout=45_000, wait_until="domcontentloaded")
                button = page.locator("button.bg-indigo-600").first
                button.wait_for(state="visible", timeout=30_000)
                button.click()
                # The site renders the generated direct link as a LinkRow.
                link = page.locator('a[href*="/d/"]').first
                link.wait_for(state="visible", timeout=60_000)
                direct = link.get_attribute("href")
                if not direct:
                    raise ValueError("direct link row had no href")
                print(f"attempt {attempt}: generated link via real page: {direct[:70]}…")

                # Download through the same browser context (cookies + UA).
                response = context.request.get(direct, timeout=180_000)
                if not response.ok:
                    raise ValueError(f"HTTP {response.status} from direct link")
                body = response.body()
                if not body:
                    raise ValueError("empty body from direct link")
                partial.write_bytes(body)
                entries = verify_zip(partial)
                size = partial.stat().st_size
                partial.replace(OUT)
                print(f"OK: {OUT} bytes={size} entries={entries}")
                browser.close()
                return 0
            except Exception as exc:  # noqa: BLE001
                print(f"attempt {attempt}: {type(exc).__name__}: {str(exc)[:180]}")
                partial.unlink(missing_ok=True)
            finally:
                page.close()

            # Fallback: the same API the page's button calls, same session.
            try:
                print(f"attempt {attempt}: API fallback (page's own endpoint)")
                page = context.new_page()
                page.goto(URL, timeout=45_000, wait_until="domcontentloaded")
                api = f"https://www.picofile.com/api/f/{FILE_ID}/generate-link"
                resp = context.request.post(api, timeout=60_000)
                if not resp.ok:
                    raise ValueError(f"generate-link HTTP {resp.status}")
                direct = resp.json().get("url")
                if not direct:
                    raise ValueError("generate-link returned no url")
                dl = context.request.get(direct, timeout=180_000)
                if not dl.ok:
                    raise ValueError(f"download HTTP {dl.status}")
                body = dl.body()
                if not body:
                    raise ValueError("empty body")
                partial.write_bytes(body)
                entries = verify_zip(partial)
                size = partial.stat().st_size
                partial.replace(OUT)
                print(f"OK (api fallback): {OUT} bytes={size} entries={entries}")
                browser.close()
                return 0
            except Exception as exc:  # noqa: BLE001
                print(f"attempt {attempt} fallback: {type(exc).__name__}: {str(exc)[:180]}")
                partial.unlink(missing_ok=True)
            finally:
                page.close()

            time.sleep(5 * attempt)
        browser.close()
    print("FAILED: all download attempts exhausted")
    return 1


if __name__ == "__main__":
    sys.exit(main())
