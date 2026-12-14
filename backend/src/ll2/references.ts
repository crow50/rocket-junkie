// The References normalizer (#10): typed links LL2 asserts about a Launch and what it involves (its
// rocket, agency, pad and program), attached to the live Launch with Asserted Provenance.
// It reads every field below that is present, whatever the detail level: at `normal` only the pad
// and program carry links; a `detailed` response also carries the Launch's own `info_urls` and the
// rocket's and agency's links (ADR-0005, ADR-0006).

import { attach, attachedReferenceUrls, liveLaunchesForSources, recordAssertion, type AssertedInput, type ReferenceKind } from "../domain";
import type { NormalizeContext, Normalizer } from "./normalizers";
import { SOURCE_NAME, type Ll2Launch } from "./shape";

interface Candidate {
  kind: ReferenceKind;
  url: string;
  title: string | null;
  /** The LL2 field it came from, such as "pad.wiki_url". */
  field: string;
}

type Obj = Record<string, unknown>;
const isObj = (v: unknown): v is Obj => typeof v === "object" && v !== null && !Array.isArray(v);
const str = (v: unknown): string | null => (typeof v === "string" && v.trim() !== "" ? v.trim() : null);

/** A web address (http or https), or null for anything else: blanks, garbage, `javascript:` and the like. */
function webUrl(v: unknown): URL | null {
  const s = str(v);
  if (!s || !URL.canParse(s)) return null;
  const u = new URL(s);
  return u.protocol === "https:" || u.protocol === "http:" ? u : null;
}

/** Social media is not a Reference (#10). Matched on the host and its subdomains. */
const SOCIAL_HOSTS = [
  "x.com", "twitter.com", "facebook.com", "instagram.com", "threads.net", "tiktok.com",
  "linkedin.com", "reddit.com", "bsky.app", "mastodon.social", "t.me", "youtube.com", "youtu.be",
];
const isSocial = (url: URL) => {
  const host = url.hostname.toLowerCase();
  return SOCIAL_HOSTS.some((h) => host === h || host.endsWith(`.${h}`));
};

/**
 * Two URLs name the same page when they differ only in the case of scheme and host, a trailing
 * slash, or a fragment.
 */
function samePageKey(u: URL): string {
  return `${u.protocol}//${u.host}${u.pathname.replace(/\/+$/, "")}${u.search}`;
}

/** The References an LL2 launch object asserts, in the order they are listed; each page once. */
function candidates(l: Ll2Launch): Candidate[] {
  const raw = l.raw;
  const out: Candidate[] = [];
  const seen = new Set<string>();
  const add = (field: string, kind: ReferenceKind, url: unknown, title: unknown) => {
    const u = webUrl(url);
    if (!u || isSocial(u) || seen.has(samePageKey(u))) return;
    seen.add(samePageKey(u));
    out.push({ kind, url: str(url)!, title: str(title), field });
  };
  const officialOrWiki = (url: unknown): ReferenceKind =>
    /(^|\.)wikipedia\.org$/i.test(webUrl(url)?.hostname ?? "") ? "wikipedia" : "official";

  if (Array.isArray(raw.info_urls)) {
    for (const info of raw.info_urls) if (isObj(info)) add("info_urls", officialOrWiki(info.url), info.url, info.title);
  }
  const config = isObj(raw.rocket) && isObj(raw.rocket.configuration) ? raw.rocket.configuration : null;
  if (config) {
    const name = config.full_name ?? config.name;
    add("rocket.configuration.info_url", "official", config.info_url, name);
    add("rocket.configuration.wiki_url", "wikipedia", config.wiki_url, name);
  }
  if (isObj(raw.pad)) {
    add("pad.wiki_url", "wikipedia", raw.pad.wiki_url, raw.pad.name);
    add("pad.map_url", "map", raw.pad.map_url, raw.pad.name);
  }
  const agency = raw.launch_service_provider;
  if (isObj(agency)) {
    add("launch_service_provider.info_url", "official", agency.info_url, agency.name);
    add("launch_service_provider.wiki_url", "wikipedia", agency.wiki_url, agency.name);
  }
  if (Array.isArray(raw.program)) {
    for (const program of raw.program) {
      if (!isObj(program)) continue;
      add("program.info_url", "official", program.info_url, program.name);
      add("program.wiki_url", "wikipedia", program.wiki_url, program.name);
    }
  }
  return out;
}

function asserted(ctx: NormalizeContext, l: Ll2Launch, field: string): AssertedInput {
  return {
    class: "Asserted",
    source: SOURCE_NAME,
    method: `ll2-${ctx.origin}`,
    retrievedAt: ctx.retrievedAt,
    sourceUrl: l.url ?? ctx.requestUrl,
    sourceField: field,
  };
}

export const references: Normalizer = {
  name: "references",
  async normalizePage(launches, ctx) {
    const { db } = ctx;
    const held = await liveLaunchesForSources(db, launches.map((l) => l.id));
    const attached = await attachedReferenceUrls(db, [...held.values()].map((l) => l.id));
    for (const l of launches) {
      const launch = held.get(l.id);
      if (!launch) continue;
      // A page already attached is left as it is, and one LL2 stops listing stays (ADR-0004).
      const known = new Set((attached.get(launch.id) ?? []).flatMap((u) => (URL.canParse(u) ? [samePageKey(new URL(u))] : [])));
      for (const { field, ...c } of candidates(l)) {
        if (known.has(samePageKey(new URL(c.url)))) continue;
        const prov = asserted(ctx, l, field);
        const { id } = await recordAssertion(db, { type: "reference", ...c }, prov);
        await attach(db, { type: "launch", id: launch.id }, { type: "reference", id }, prov);
      }
    }
  },
};
