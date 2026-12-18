#!/usr/bin/env python3
"""A stand-in for the read API (docs/api.md), so a test on a phone can change a Launch at will.

    fake_backend.py serve                 answer on 127.0.0.1:8787
    fake_backend.py go --in 13            one Launch, Go, with its Target time 13 minutes from now
    fake_backend.py hold                  the same Launch, now On Hold
    fake_backend.py move --by 60          its Target time 60 minutes later
    fake_backend.py scrub --in 1440       replaced by its next try, as the real list shows a scrub
    fake_backend.py flown --ago 90        a Launch that lifted off 90 minutes ago, and one 3 hours ahead

The server reads the state file on every request, so changes need no restart.
"""
import argparse
import datetime as dt
import hashlib
import json
import pathlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

STATE = pathlib.Path(__file__).resolve().parents[2] / "app/build/device/fake-state.json"


def stamp(moment):
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")


def now():
    return dt.datetime.now(dt.timezone.utc).replace(microsecond=0)


def launch(number, target, previous=None):
    return {
        "id": f"device-test-{number}",
        "name": f"Device Test {number}",
        "status": "Go for Launch",
        "statusAbbrev": "Go",
        "targetTime": stamp(target),
        "targetTimePrecision": "Second",
        "dateTbd": False,
        "timeTbd": False,
        "windowStart": stamp(target),
        "windowEnd": stamp(target + dt.timedelta(hours=2)),
        "rocket": "Test Rocket",
        "agency": "Test Agency",
        "mission": None,
        "missionDescription": None,
        "pad": {"name": "Test Pad", "latitude": 28.5619, "longitude": -80.5774},
        "streams": [],
        "references": [],
        "scrub": None,
        "previousLaunchId": previous,
        "nextLaunchId": None,
    }


def load():
    return json.loads(STATE.read_text()) if STATE.exists() else []


def save(launches):
    STATE.parent.mkdir(parents=True, exist_ok=True)
    STATE.write_text(json.dumps(launches, indent=1))


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        launches = load()
        data_as_of = stamp(now())
        if self.path == "/launches":
            # Only the latest try is listed; a scrubbed one, replaced by its next try, stays readable by id.
            body = {"dataAsOf": data_as_of, "launches": [l for l in launches if not l["nextLaunchId"]]}
        else:
            found = [l for l in launches if self.path == f"/launches/{l['id']}"]
            if not found:
                return self.send_error(404)
            body = {"dataAsOf": data_as_of, "launch": found[0]}
        payload = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("ETag", '"%s"' % hashlib.sha256(payload).hexdigest()[:16])
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("command", choices=["serve", "go", "hold", "move", "scrub", "flown"])
    parser.add_argument("--in", dest="minutes", type=int, default=13)
    parser.add_argument("--by", type=int, default=60)
    parser.add_argument("--ago", type=int, default=90)
    parser.add_argument("--port", type=int, default=8787)
    args = parser.parse_args()

    if args.command == "serve":
        ThreadingHTTPServer(("127.0.0.1", args.port), Handler).serve_forever()
    later = now() + dt.timedelta(minutes=args.minutes)
    if args.command == "flown":
        done = launch(1, now() - dt.timedelta(minutes=args.ago))
        done.update(status="Launch Successful", statusAbbrev="Success")
        save([launch(2, now() + dt.timedelta(minutes=180)), done])
        return
    if args.command == "go":
        save([launch(1, later)])
        return
    launches = load()
    if not launches:
        parser.error("run `go` first")
    current = launches[0]
    if args.command == "hold":
        current.update(status="On Hold", statusAbbrev="Hold")
    elif args.command == "move":
        target = dt.datetime.fromisoformat(current["targetTime"].replace("Z", "+00:00"))
        moved = target + dt.timedelta(minutes=args.by)
        current.update(targetTime=stamp(moved), windowStart=stamp(moved), windowEnd=stamp(moved + dt.timedelta(hours=2)))
    else:
        number = int(current["id"].rsplit("-", 1)[1])
        current["nextLaunchId"] = f"device-test-{number + 1}"
        current["scrub"] = {
            "evidence": "Scrub inferred: the device test replaced this try",
            "provenance": {
                "class": "Derived",
                "agent": {"kind": "rule", "name": "scrub-inference", "version": "1"},
                "method": "target-time-moved",
                "retrievedAt": stamp(now()),
                "sourceUrl": None,
            },
        }
        launches.insert(0, launch(number + 1, later, previous=current["id"]))
    save(launches)


if __name__ == "__main__":
    main()
