// The `images` of a Launch or an Event (#31): pictures from NASA's image and video library that the rule in
// src/imagery/match.ts attached to it, newest first. Only the Launch's and the Event's own pages carry them, not the lists.
// Always Derived: a picture is ours by the match, and the rule's inputs are in its Provenance.

import { METHOD, RULE } from "../imagery/match";

interface ImageRow {
  nasa_id: string;
  title: string;
  date: string;
  photographer: string;
  thumbnail_url: string;
  image_url: string;
  width: number | null;
  height: number | null;
  library_url: string;
  rule_version: string;
  keyword: string;
  name: string;
  name_form: string;
  window_start: string;
  window_end: string;
  anchor: string;
  credit: string;
  retrieved_at: string;
  source_url: string;
}

export async function imagesFor(db: D1Database, type: "launch" | "event", id: number) {
  const { results } = await db
    .prepare(
      `SELECT i.nasa_id, i.title, i.date, i.photographer, i.thumbnail_url, i.image_url, i.width, i.height, i.library_url,
         m.rule_version, m.keyword, m.name, m.name_form, m.window_start, m.window_end, m.anchor, m.credit, m.retrieved_at, m.source_url
       FROM image_match m JOIN nasa_image i ON i.id = m.image_id
       WHERE m.subject_type = ? AND m.subject_id = ? ORDER BY i.date DESC, i.nasa_id`,
    )
    .bind(type, id)
    .all<ImageRow>();
  return results.map((r) => ({
    // The library's own id, which is also the key of the picture within a page.
    id: r.nasa_id,
    title: r.title,
    date: r.date,
    // As the library gives it, for example "NASA/Jonathan Shaban". The client writes "Image: " before it.
    credit: r.photographer,
    thumbnailUrl: r.thumbnail_url,
    imageUrl: r.image_url,
    width: r.width,
    height: r.height,
    libraryUrl: r.library_url,
    provenance: {
      class: "Derived",
      agent: { kind: "rule", name: RULE, version: r.rule_version },
      method: METHOD,
      retrievedAt: r.retrieved_at,
      sourceUrl: r.source_url,
      // The inputs of the rule that held, so "Why am I seeing this?" can say what matched.
      inputs: { keyword: r.keyword, name: r.name, nameForm: r.name_form, windowStart: r.window_start, windowEnd: r.window_end, anchor: r.anchor, credit: r.credit },
    },
  }));
}
