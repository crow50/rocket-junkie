// Which Events the list shows by default (issue #28). One tested table, so the rules change without an app
// release: the app only follows the `group` an Event is served with.
//
//   always       listed whatever else is known: spacewalks, dockings and the like.
//   with-stream  listed only when the Event has a Stream that is not hidden.
//   press        never in the default view (a Press Event).

export type EventGroup = "always" | "with-stream" | "press";

const ALWAYS = new Set([
  "EVA",
  "Docking",
  "Spacecraft Undocking",
  "Spacecraft Berthing",
  "Spacecraft Capture",
  "Spacecraft Release",
  "Spacecraft Landing",
  "Spacecraft Relocation",
  "Splashdown", // not seen in LL2 yet
]);
const WITH_STREAM = new Set(["Flyby", "Static Fire", "Rollout", "Orbital Insertion", "Change of Command", "Spacecraft Event"]);
const PRESS = new Set(["Press Event"]);

/** The types the table knows. Anything else is counted and treated as `with-stream`. */
export const KNOWN_EVENT_TYPES = new Set([...ALWAYS, ...WITH_STREAM, ...PRESS]);

export function eventGroup(typeName: string | null): EventGroup {
  if (typeName !== null && PRESS.has(typeName)) return "press";
  if (typeName !== null && ALWAYS.has(typeName)) return "always";
  return "with-stream";
}

export const isKnownEventType = (typeName: string | null): boolean => typeName !== null && KNOWN_EVENT_TYPES.has(typeName);
