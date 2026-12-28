#!/usr/bin/env python3
"""A stand-in for the read API (docs/api.md), so a test on a phone can change a Launch at will.

    fake_backend.py serve                 answer on 127.0.0.1:8787
    fake_backend.py go --in 13            one Launch, Go, with its Target time 13 minutes from now
    fake_backend.py hold                  the same Launch, now On Hold
    fake_backend.py move --by 60          its Target time 60 minutes later
    fake_backend.py scrub --in 1440       replaced by its next try, as the real list shows a scrub
    fake_backend.py flown --ago 90        a Launch that lifted off 90 minutes ago, and one 3 hours ahead
    fake_backend.py inflight --ago 4      one Launch In Flight that lifted off 4 minutes ago, no stream, with a planned timeline
    fake_backend.py events                five Events: one Underway with a live stream, a docking, a landing, a press event and a test

`go`, `inflight` and `flown` take `--stream` (a YouTube stream, live for `inflight`) and `--ship` (a rocketDetail with the ship's landing, #177).
Every Launch carries a planned timeline (T-40 minutes to T+9 minutes), for the tracker (#55) and the mission clock (#198).

The server reads the state file on every request, so changes need no restart.
"""
import argparse
import datetime as dt
import hashlib
import json
import pathlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

STATE = pathlib.Path(__file__).resolve().parents[2] / "app/build/device/fake-state.json"
EVENTS = pathlib.Path(__file__).resolve().parents[2] / "app/build/device/fake-events.json"

STEPS = [
    (-2400, "Propellant load begins"), (-600, "Terminal count begins"), (-60, "Final checks"), (0, "Liftoff"), (62, "Max Q"),
    (145, "Boostback burn"), (160, "Hot staging"), (389, "Booster landing"), (540, "Engine cutoff"),
]


def provenance():
    return {
        "class": "Asserted",
        "agent": {"kind": "source", "name": "Launch Library 2", "version": None},
        "method": "device-test",
        "retrievedAt": stamp(now()),
        "sourceUrl": None,
    }


def stream(live):
    return {
        "id": "device-stream-1", "url": "https://www.youtube.com/watch?v=HTJjdMPllkQ", "title": "Device Test webcast", "publisher": "Test Agency",
        "ll2Type": {"id": 1, "name": "Official Webcast"}, "language": "English", "playbackKind": "youtube", "hidden": False,
        "hiddenReason": None, "live": live, "provenance": provenance(),
    }


def ship_detail():
    landing = {
        "attempt": True, "success": None, "description": "Ship 99 will attempt to return to its launch site.", "downrangeKm": 0,
        "location": {"name": "Orbital Launch Mount B", "abbrev": "OLM-B"}, "latitude": 28.5619, "longitude": -80.5774,
        "type": {"name": "Return to Launch Site", "abbrev": "RTLS"}, "weather": None,
    }
    return {
        "vehicle": {"fullName": "Test Rocket", "variant": None, "reusable": False, "lengthM": 120, "diameterM": 9, "liftoffMassT": 5000,
                    "thrustKn": 74000, "leoCapacityKg": 100000, "gtoCapacityKg": None, "maidenFlight": "2023-04-20",
                    "totalLaunches": 12, "successfulLaunches": 9, "failedLaunches": 3, "attemptedLandings": 8, "successfulLandings": 7},
        "boosters": [{"type": "Core", "reused": True, "flightNumber": 3, "serialNumber": "B-7", "previousFlightDate": None,
                      "turnaroundSeconds": None, "flights": 3, "attemptedLandings": 2, "successfulLandings": 2,
                      "landing": dict(landing, description="Booster B-7 will return to its launch site.")}],
        "spacecraft": [{"name": "Ship 99", "serialNumber": "S99", "landing": landing}],
        "provenance": provenance(),
    }


def stamp(moment):
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")


def now():
    return dt.datetime.now(dt.timezone.utc).replace(microsecond=0)


def launch(number, target, previous=None, live=None, ship=False):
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
        "state": "go",
        "overdueAfter": stamp(target + dt.timedelta(minutes=30)),
        "provenance": provenance(),
        "timeline": {"steps": [{"offsetSeconds": o, "name": n, "description": None} for o, n in STEPS], "provenance": provenance()},
        "rocketDetail": ship_detail() if ship else None,
        "streams": [] if live is None else [stream(live)],
        "references": [],
        "scrub": None,
        "previousLaunchId": previous,
        "nextLaunchId": None,
    }


def event(number, name, kind, start, minutes, group="always", live=False, location="International Space Station"):
    return {
        "id": str(number), "name": name, "type": {"id": str(number), "name": kind}, "group": group, "date": stamp(start),
        "datePrecision": "Minute", "dateTbd": False, "timeTbd": False, "durationSeconds": minutes * 60, "location": location,
        "description": "A device test event.", "webcastLive": live, "lastUpdated": stamp(now()), "launchIds": [],
        "streams": [stream(True)] if live else [], "references": [], "provenance": provenance(),
    }


def load_events():
    return json.loads(EVENTS.read_text()) if EVENTS.exists() else []


def load():
    return json.loads(STATE.read_text()) if STATE.exists() else []


def save(launches):
    STATE.parent.mkdir(parents=True, exist_ok=True)
    STATE.write_text(json.dumps(launches, indent=1))


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        launches = load()
        data_as_of = stamp(now())
        if self.path == "/events":
            return self.send_json({"dataAsOf": data_as_of, "events": load_events()})
        if self.path.startswith("/events/"):
            found = [e for e in load_events() if self.path == f"/events/{e['id']}"]
            return self.send_json({"dataAsOf": data_as_of, "event": found[0]}) if found else self.send_error(404)
        if self.path == "/launches":
            # Only the latest try is listed; a scrubbed one, replaced by its next try, stays readable by id.
            body = {"dataAsOf": data_as_of, "launches": [l for l in launches if not l["nextLaunchId"]]}
        else:
            found = [l for l in launches if self.path == f"/launches/{l['id']}"]
            if not found:
                return self.send_error(404)
            body = {"dataAsOf": data_as_of, "launch": found[0]}
        self.send_json(body)

    def send_json(self, body):
        payload = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("ETag", '"%s"' % hashlib.sha256(payload).hexdigest()[:16])
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("command", choices=["serve", "go", "hold", "move", "scrub", "flown", "inflight", "events"])
    parser.add_argument("--stream", action="store_true")
    parser.add_argument("--ship", action="store_true")
    parser.add_argument("--in", dest="minutes", type=int, default=13)
    parser.add_argument("--by", type=int, default=60)
    parser.add_argument("--ago", type=int, default=90)
    parser.add_argument("--port", type=int, default=8787)
    args = parser.parse_args()

    if args.command == "serve":
        ThreadingHTTPServer(("127.0.0.1", args.port), Handler).serve_forever()
    later = now() + dt.timedelta(minutes=args.minutes)
    live = False if args.stream else None
    if args.command == "events":
        t = now()
        EVENTS.parent.mkdir(parents=True, exist_ok=True)
        EVENTS.write_text(json.dumps([
            event(1, "Device EVA", "EVA", t - dt.timedelta(minutes=30), 360, live=True),
            event(2, "Device Docking", "Docking", t + dt.timedelta(hours=3), 30),
            event(3, "Device Landing", "Landing", t + dt.timedelta(hours=6), 20, location="Starbase"),
            event(4, "Device Press Conference", "Press Conference", t + dt.timedelta(hours=2), 45, group="press"),
            event(5, "Device Static Fire", "Static Fire", t + dt.timedelta(hours=8), 10, location="Starbase"),
        ], indent=1))
        return
    if args.command == "inflight":
        flying = launch(1, now() - dt.timedelta(minutes=args.ago), live=True if args.stream else None, ship=args.ship)
        flying.update(status="Launch in Flight", statusAbbrev="In Flight", state="in-flight", overdueAfter=None)
        save([flying])
        return
    if args.command == "flown":
        done = launch(1, now() - dt.timedelta(minutes=args.ago), live=live, ship=args.ship)
        done.update(status="Launch Successful", statusAbbrev="Success", state="success", overdueAfter=None)
        save([launch(2, now() + dt.timedelta(minutes=180)), done])
        return
    if args.command == "go":
        save([launch(1, later, live=live, ship=args.ship)])
        return
    launches = load()
    if not launches:
        parser.error("run `go` first")
    current = launches[0]
    if args.command == "hold":
        current.update(status="On Hold", statusAbbrev="Hold", state="hold")
    elif args.command == "move":
        target = dt.datetime.fromisoformat(current["targetTime"].replace("Z", "+00:00"))
        moved = target + dt.timedelta(minutes=args.by)
        current.update(targetTime=stamp(moved), windowStart=stamp(moved), windowEnd=stamp(moved + dt.timedelta(hours=2)))
    else:
        number = int(current["id"].rsplit("-", 1)[1])
        current["nextLaunchId"] = f"device-test-{number + 1}"
        current.update(status="Scrubbed", statusAbbrev="Scrubbed", state="scrubbed")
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
