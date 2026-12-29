"""Read the local Orbit debug API over a temporary ADB forward. Python 3.9+."""
import argparse
import hashlib
import http.client
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time


def read_image(headers, body):
    size = int(headers["Content-Length"])
    if not 0 < size <= 4194304:
        raise ValueError("Invalid JPEG length")
    image = body.read(size)
    if len(image) != size or not image.startswith(b"\xff\xd8") or not image.endswith(b"\xff\xd9"):
        raise ValueError("Incomplete JPEG")
    return {"frameId": int(headers["X-Frame-Id"]), "capturedMs": int(headers["X-Captured-Ms"]),
            "width": int(headers["X-Width"]), "height": int(headers["X-Height"])}, image


def pictures(args, port, token):
    def get(url):
        conn = http.client.HTTPConnection("127.0.0.1", port, timeout=12)
        conn.request("GET", "/v1/" + url, headers={"Authorization": "Bearer " + token})
        response = conn.getresponse()
        if response.status != 200:
            reason = response.read(512).decode("utf-8", "replace")
            conn.close()
            sys.exit(f"HTTP {response.status} {reason}")
        return conn, response

    if args.endpoint == "frame":
        conn, response = get("frame.jpg" + (f"?id={args.id}" if args.id else ""))
        try:
            meta, image = read_image(response.headers, response)
            with args.output.open("xb") as out:
                out.write(image)
            print(json.dumps(dict(meta, file=str(args.output))))
        finally:
            conn.close()
        return

    def snapshot(cursor):
        conn, response = get(f"snapshot?after={cursor}")
        try:
            return json.loads(response.read())
        finally:
            conn.close()

    deadline = time.monotonic() + args.wait
    first = snapshot(0)
    while not first["status"].get("latestFrameId"):
        if not first["status"].get("videoEnabled"):
            sys.exit("Enable live frames in Debug settings first.")
        if time.monotonic() >= deadline:
            sys.exit("No frames. Check sharing, game foreground and running task.")
        time.sleep(0.4)
        first = snapshot(0)

    args.output.mkdir(parents=True, exist_ok=False)
    conn, response = get("stream.mjpeg")
    frames = {}
    cursor = 0
    start = time.monotonic()
    last_poll = start
    try:
        with (args.output / "index.jsonl").open("x", encoding="utf-8") as out:
            def emit(obj):
                line = json.dumps(obj, ensure_ascii=False)
                print(line, file=out, flush=True)
                print(line, flush=True)

            def record(data):
                nonlocal cursor
                cursor = data["cursor"]
                emit({"type": "snapshot", **{key: data[key] for key in
                      ("session", "timeMs", "cursor", "gap", "status", "events")}})

            record(first)
            while time.monotonic() - start < args.seconds:
                line = response.readline(256)
                if not line or line == b"--orbit--\r\n":
                    break
                if line != b"--orbit\r\n":
                    raise ValueError("Invalid MJPEG boundary")
                headers = http.client.parse_headers(response)
                meta, image = read_image(headers, response)
                if response.read(2) != b"\r\n":
                    raise ValueError("Invalid MJPEG terminator")
                name = f"{meta['frameId']:010}.jpg"
                (args.output / name).write_bytes(image)
                frames[meta["frameId"]] = hashlib.sha256(image).digest()
                emit(dict(meta, type="frame", file=name))
                if len(frames) == 1:
                    # Verify that indexed lookup returns exactly the streamed JPEG.
                    check, result = get(f"frame.jpg?id={meta['frameId']}")
                    try:
                        other, copy = read_image(result.headers, result)
                        if other != meta or hashlib.sha256(copy).digest() != frames[meta["frameId"]]:
                            raise ValueError("JPEG mismatch")
                    finally:
                        check.close()
                if time.monotonic() - last_poll >= 0.5:
                    record(snapshot(cursor))
                    last_poll = time.monotonic()
            record(snapshot(cursor))
    finally:
        conn.close()


def main():
    bundled = Path(__file__).resolve().parents[2] / "orbit-tools/sdk/platform-tools/adb.exe"
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("endpoint", nargs="?", default="snapshot",
                        choices=["status", "events", "config", "snapshot", "frame", "stream"])
    parser.add_argument("--adb", default=os.getenv("ADB") or shutil.which("adb") or str(bundled))
    parser.add_argument("-s", "--serial", default=os.getenv("ANDROID_SERIAL"))
    parser.add_argument("--after", type=int, default=0)
    parser.add_argument("--watch", type=float, metavar="SECONDS", help="poll, minimum 0.5 seconds")
    parser.add_argument("--output", type=Path, help="new JPEG path (frame) or new directory (stream)")
    parser.add_argument("--id", type=int, help="exact frame ID, defaults to latest")
    parser.add_argument("--seconds", type=float, default=10, help="stream capture duration")
    parser.add_argument("--wait", type=float, default=60, help="seconds to wait for a running task")
    args = parser.parse_args()
    if args.endpoint in ("stream", "frame"):
        if not args.output or args.watch is not None or args.after:
            parser.error("frame/stream require --output and do not accept --watch or --after")
        if args.output.exists():
            parser.error("--output must be a new path")
        if not 0 < args.seconds <= 3600 or not 0 <= args.wait <= 3600:
            parser.error("invalid duration")
    if args.id is not None and (args.endpoint != "frame" or args.id < 1):
        parser.error("--id requires frame and a positive ID")
    if not 0 <= args.after < 10**18 or (args.watch is not None and not 0.5 <= args.watch <= 3600):
        parser.error("invalid cursor or interval")
    if args.after and args.endpoint not in ("events", "snapshot"):
        parser.error("--after requires events or snapshot")

    def adb(*cmd):
        prefix = [args.adb] + (["-s", args.serial] if args.serial else [])
        return subprocess.run(prefix + list(cmd), capture_output=True, timeout=10,
                              check=True).stdout.decode("utf-8").strip()

    # Never pass the token on the command line or include it in diagnostics.
    try:
        info = json.loads(adb("exec-out", "run-as", "dev.orbit.nte", "cat", "cache/orbit-debug.json"))
        device_port, token = int(info["port"]), info["token"]
        if not 1 <= device_port <= 65535 or not isinstance(token, str) or len(token) != 32:
            raise ValueError()
    except (subprocess.CalledProcessError, ValueError, KeyError, TypeError):
        sys.exit("Check adb devices, select one device (-s), and enable Settings > Debug service in the debug APK.")
    port = int(adb("forward", "tcp:0", f"tcp:{device_port}"))
    try:
        if args.endpoint in ("frame", "stream"):
            return pictures(args, port, token)
        while True:
            conn = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
            try:
                url = "/v1/" + args.endpoint
                if args.after:
                    url += f"?after={args.after}"
                conn.request("GET", url, headers={"Authorization": "Bearer " + token})
                response = conn.getresponse()
                if response.status != 200:
                    sys.exit(f"HTTP {response.status}. Check settings and reconnect.")
                data = json.loads(response.read())
                print(json.dumps(data, ensure_ascii=False), flush=True)
                args.after = data.get("cursor", 0)
            finally:
                conn.close()
            if args.watch is None:
                break
            time.sleep(args.watch)
    finally:
        adb("forward", "--remove", f"tcp:{port}")


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    try:
        main()
    except KeyboardInterrupt:
        pass
    except (OSError, subprocess.SubprocessError, http.client.HTTPException, ValueError) as exc:
        sys.exit(f"{type(exc).__name__}: check ADB and the debug service, then reconnect.")
