#!/usr/bin/env python3
"""Upload the release APK to Picofile via the site's own tus protocol.

Reverse-engineered from the real page's uploader JS
(/_next/static/chunks/3b03kjia948gh.js):
  POST /uploads   headers: Tus-Resumable, Upload-Length, Upload-Metadata
  -> Location header = upload URL
  PATCH <location>   headers: Upload-Offset, Content-Type: application/offset+octet-stream
  -> 204 with new offset; repeat until complete

No credentials are used: anonymous upload is the service's public flow.
The script prints the resulting download/delete links only if the server
provides them (the upload response body/headers) — never invents them.
"""
import base64
import sys
import time
from pathlib import Path

import requests

BASE = "https://www.picofile.com"
UA = ("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/126.0 Safari/537.36")
CHUNK = 1_048_576


def main() -> int:
    path = Path(sys.argv[1] if len(sys.argv) > 1 else "/tmp/release_verify/apk_from_release.apk")
    if not path.is_file():
        print(f"missing file: {path}")
        return 1
    size = path.stat().st_size
    sess = requests.Session()
    sess.headers["User-Agent"] = UA
    # Warm-up like a browser (cookies / anti-bot session)
    for attempt in range(3):
        try:
            sess.get(BASE + "/", timeout=30)
            break
        except Exception as exc:  # noqa: BLE001
            print(f"page warmup attempt {attempt}: {type(exc).__name__}")
            time.sleep(3)

    meta = "".join([
        "filename ",
        base64.b64encode(path.name.encode()).decode(),
        ",filetype ",
        base64.b64encode(b"application/vnd.android.package-archive").decode(),
    ])
    create = sess.post(
        f"{BASE}/uploads",
        headers={
            "Tus-Resumable": "1.0.0",
            "Upload-Length": str(size),
            "Upload-Metadata": meta,
            "Origin": BASE,
            "Referer": f"{BASE}/",
        },
        timeout=60,
    )
    print(f"POST /uploads -> {create.status_code}")
    if create.status_code not in (200, 201):
        print("headers:", dict(create.headers))
        print("body:", create.text[:300])
        return 1
    location = create.headers.get("Location") or create.headers.get("location")
    if not location:
        print("no Location header in response:", dict(create.headers))
        return 1
    if location.startswith("/"):
        location = BASE + location
    print("upload url:", location[:100])

    offset = 0
    last_headers = None
    with path.open("rb") as f:
        while offset < size:
            f.seek(offset)
            data = f.read(CHUNK)
            patch = sess.patch(
                location,
                headers={
                    "Tus-Resumable": "1.0.0",
                    "Upload-Offset": str(offset),
                    "Content-Type": "application/offset+octet-stream",
                    "Origin": BASE,
                    "Referer": f"{BASE}/",
                },
                data=data,
                timeout=180,
            )
            if patch.status_code not in (200, 204):
                print(f"PATCH -> {patch.status_code} at offset {offset}: {patch.text[:200]}")
                return 1
            last_headers = dict(patch.headers)
            offset = int(patch.headers.get("Upload-Offset", offset + len(data)))
            print(f"offset {offset}/{size} ({offset * 100 // size}%)")

    if not last_headers:
        print("no PATCH response captured")
        return 1
    result = last_headers.get("Storage-Result") or last_headers.get("storage-result")
    slug = last_headers.get("Storage-Slug") or last_headers.get("storage-slug")
    token = last_headers.get("Storage-DeleteToken") or last_headers.get("storage-deletetoken")
    retention = last_headers.get("Storage-RetentionDays") or last_headers.get("storage-retentiondays")
    print("Storage-Result:", result)
    print("Storage-RetentionDays:", retention)
    if result != "stored" or not slug:
        print("upload not accepted by storage:", {k: v for k, v in last_headers.items() if k.lower().startswith("storage")})
        return 1
    download_url = f"{BASE}/f/{slug}/{path.name.lower().replace(' ', '-')}.zip"
    print("DOWNLOAD_URL:", download_url)
    if token:
        print("DELETE_URL (do not share):", f"{BASE}/f/{slug}/delete?token={token}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
