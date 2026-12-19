// The Stream rules (#7) run over REAL `detailed` captures taken 2026-12-19 (see test/fixtures/ll2/README.md).
import { describe, expect, it } from "vitest";
import { streamList } from "../src/ll2/shape";
import { DEFAULT_RANKING, hiddenReason, playbackKind, rankStreams } from "../src/streams";
import amazon from "./fixtures/ll2/captured/lookup-detailed-9b9db235-8ffb-4569-b09b-0e852ad231a0.json";
import ariane from "./fixtures/ll2/captured/lookup-detailed-22e117bf-041c-49d5-9d09-7b180036e143.json";
import starship from "./fixtures/ll2/captured/lookup-detailed-82873f6f-dc68-46bd-a3cb-456a3871ed27.json";
import ussf494 from "./fixtures/ll2/captured/lookup-detailed-0825dab9-0f0f-4855-818e-3e88038d5799.json";

/** The ranked Streams of a capture, as `publisher (language)`. */
function ranked(capture: unknown, ranking = DEFAULT_RANKING) {
  const streams = streamList(capture as Record<string, unknown>)!.map((s) => ({ ...s, live: s.live === true }));
  return rankStreams(streams, ranking).map((s) => `${s.publisher} (${s.language})`);
}
const streamsOf = (capture: unknown) => streamList(capture as Record<string, unknown>)!;

describe("Streams from real captures", () => {
  it("records a SpaceX Launch with only an X webcast as one hidden open link", () => {
    const [only, ...rest] = streamsOf(ussf494);
    expect(rest).toEqual([]);
    expect(only).toMatchObject({ publisher: "X", typeName: "Official Webcast" });
    expect(playbackKind(only.url)).toBe("open_link");
    expect(hiddenReason(only.url)).not.toBeNull();
  });

  it("plays every YouTube watch link in the real captures and hides only X", () => {
    for (const capture of [amazon, ariane, starship, ussf494]) {
      for (const s of streamsOf(capture)) {
        const x = new URL(s.url).hostname === "x.com";
        expect(playbackKind(s.url), s.url).toBe(x ? "open_link" : "youtube");
        expect(hiddenReason(s.url) !== null, s.url).toBe(x);
      }
    }
  });

  it("ranks by LL2 type, with The Space Devs' post-launch video last", () => {
    expect(ranked(amazon)).toEqual(["X (English)", "Spaceflight Now (English)", "The Space Devs (English)"]);
    expect(ranked(starship)).toEqual(["NASASpaceflight (English)", "SPACE AFFAIRS (English)"]);
  });

  // Evidence on the priority setting, not a verdict: Ariane lists three Official Webcasts with priorities
  // 10 (Arianespace, English), 11 (ESA) and 12 (Arianespace, French). Higher-first puts the French one
  // first; lower-first puts the English one first. Ranking does not look at language.
  it("shows what each priority direction does with three Official Webcasts", () => {
    expect(ranked(ariane)).toEqual(["Arianespace (French)", "European Space Agency, ESA (English)", "Arianespace (English)"]);
    expect(ranked(ariane, { ...DEFAULT_RANKING, higherPriorityFirst: false })).toEqual([
      "Arianespace (English)",
      "European Space Agency, ESA (English)",
      "Arianespace (French)",
    ]);
  });
});
