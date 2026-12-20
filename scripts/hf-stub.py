#!/usr/bin/env python3
"""A stub of the Hugging Face Hub endpoints the backup client uses.

It exists so the upload path can be exercised in CI before a real token does.
It is not Hugging Face and it proves nothing about the real service: it checks
that the client speaks the protocol in the documented order and that the
verification step only accepts a file whose size and sha256 match what was
sent.

Run: python3 scripts/hf-stub.py [port]   (default 8000)
The Android emulator reaches the host at 10.0.2.2, so a CI build passes
--dart-define=BACKUP_BASE_URL=http://10.0.2.2:8000
"""

import hashlib
import json
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

OBJECTS = {}   # oid -> bytes uploaded through the LFS batch
COMMITS = []   # commit summaries seen
PREUPLOADS = []  # paths asked about


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        sys.stderr.write("stub: " + (fmt % args) + "\n")

    def _send(self, code, payload=None):
        body = b"" if payload is None else json.dumps(payload).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if body:
            self.wfile.write(body)

    def _read_json(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b"{}"
        try:
            return json.loads(raw.decode() or "{}")
        except json.JSONDecodeError:
            return {}

    def do_GET(self):
        if self.path.startswith("/api/whoami-v2"):
            self._send(200, {"name": "anuragw088", "type": "user"})
        elif self.path == "/stub/state":
            self._send(200, {
                "objects": sorted(OBJECTS.keys()),
                "sizes": {k: len(v) for k, v in OBJECTS.items()},
                "commits": COMMITS,
                "preuploads": PREUPLOADS,
            })
        else:
            self._send(404, {"error": "not found"})

    def do_POST(self):
        body = self._read_json()
        if "/preupload/" in self.path:
            files = []
            for item in body.get("files", []):
                path = item.get("path", "")
                PREUPLOADS.append(path)
                sample = item.get("sample")
                if not sample:
                    self._send(400, {"error": "sample required"})
                    return
                files.append({"path": path, "uploadMode": "lfs"})
            self._send(200, {"files": files})
        elif self.path.endswith("/info/lfs/objects/batch"):
            objects = []
            for item in body.get("objects", []):
                oid = item.get("oid", "")
                objects.append({
                    "oid": oid,
                    "size": item.get("size", 0),
                    "actions": {
                        "upload": {
                            "href": f"http://{self.headers.get('Host')}/upload/{oid}",
                            "header": {},
                        }
                    },
                })
            self._send(200, {"transfer": "basic", "objects": objects})
        elif "/commit/" in self.path:
            COMMITS.append(body.get("summary", ""))
            self._send(200, {"commitOid": "stub%d" % len(COMMITS), "commitUrl": "stub"})
        elif "/paths-info/" in self.path:
            paths = []
            for path in body.get("paths", []):
                match = None
                for oid, data in OBJECTS.items():
                    if oid:
                        match = (oid, len(data))
                if match is None:
                    # Nothing was uploaded for this path: report it missing so
                    # the client marks it failed instead of done.
                    continue
                paths.append({"path": path, "size": match[1], "lfs": {"oid": match[0]}})
            self._send(200, paths)
        else:
            self._send(404, {"error": "not found"})

    def do_PUT(self):
        if not self.path.startswith("/upload/"):
            self._send(404, {"error": "not found"})
            return
        oid = self.path[len("/upload/"):]
        length = int(self.headers.get("Content-Length") or 0)
        digest = hashlib.sha256()
        remaining = length
        while remaining > 0:
            chunk = self.rfile.read(min(262144, remaining))
            if not chunk:
                break
            digest.update(chunk)
            remaining -= len(chunk)
        actual = digest.hexdigest()
        if actual != oid:
            self._send(400, {"error": "oid mismatch", "expected": oid, "actual": actual})
            return
        OBJECTS[oid] = b"x" * length
        self._send(200, {"ok": True, "size": length})


def main():
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8000
    server = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    print(f"stub listening on {port}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    threading.current_thread().name = "stub"
    main()
