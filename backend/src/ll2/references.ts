// The References normalizer (#10): typed pages LL2 asserts about a Launch and what it involves (its
// rocket, agency, pad and program), attached to the live Launch with Asserted Provenance. A scrubbed
// try is left as it is (ADR-0004).
//
// The field decides the type. The Launch's own `info_urls` come only with `detailed` responses; the
// other fields are read from whatever a response carries. Which of them `normal` responses carry is
// unconfirmed until a real capture.

import {
  addAttachmentFields,
  attach,
  liveLaunchesForSources,
  recordAssertion,
  referencesAssertedBy,
  scrubbedAmong,
  updateReference,
  withdrawAttachment,
  type AssertedReference,
  type ReferenceAbout,
  type ReferenceDetails,
  type ReferenceKind,
} from "../domain";
import type { NormalizeContext, Normalizer } from "./normalizers";
import type { Settings } from "./settings";
import { isObj, ll2Assertion, SOURCE_NAME, str, type Ll2Launch } from "./shape";

type Obj = Record<string, unknown>;

const KINDS: Record<string, ReferenceKind> = { info_url: "official", wiki_url: "wikipedia", map_url: "map" };

/** The LL2 objects that carry pages, in the order their References are listed. */
const OBJECTS: { about: ReferenceAbout; path: string; keys: string[]; find: (raw: Obj) => unknown }[] = [
  {
    about: "rocket",
    path: "rocket.configuration",
    keys: ["info_url", "wiki_url"],
    find: (raw) => (isObj(raw.rocket) ? raw.rocket.configuration : null),
  },
  { about: "pad", path: "pad", keys: ["wiki_url", "map_url"], find: (raw) => raw.pad },
  { about: "agency", path: "launch_service_provider", keys: ["info_url", "wiki_url"], find: (raw) => raw.launch_service_provider },
  { about: "program", path: "program", keys: ["info_url", "wiki_url"], find: (raw) => raw.program },
];

/**
 * What a page seen in each field is about, and its type. A page seen in several fields takes these
 * from the first of them here: the objects come before the Launch's own list, which says less.
 */
const FIELDS = new Map<string, { about: ReferenceAbout; kind: ReferenceKind }>([
  ...OBJECTS.flatMap(({ about, path, keys }) => keys.map((key) => [`${path}.${key}`, { about, kind: KINDS[key] }] as const)),
  ["info_urls", { about: "launch", kind: "official" }],
]);

/** One page as a response lists it, under every field that has it. */
interface Listed {
  url: string;
  /** The source's title for the page; only `info_urls` entries have one. */
  title: string | null;
  /** Field of origin to the name of what that field's object is. */
  names: Map<string, string | null>;
}

/** An https URL, or null for anything else: http, garbage, `javascript:` and the like. */
function httpsUrl(s: string): URL | null {
  if (!URL.canParse(s)) return null;
  const u = new URL(s);
  return u.protocol === "https:" ? u : null;
}

function isSocial(url: URL, settings: Settings): boolean {
  const host = url.hostname.toLowerCase();
  return settings.socialHosts.some((h) => host === h || host.endsWith(`.${h}`));
}

/** Two URLs name the same page when they differ only in the case of scheme and host, or a trailing slash. */
const pageKey = (u: URL) => `${u.host}${u.pathname.replace(/\/+$/, "")}${u.search}${u.hash}`;

/**
 * The pages a response lists, keyed by `pageKey`, and the fields it speaks for: those it would have
 * listed a page under had there been one. An absent object, or one without the field, speaks for
 * nothing (ADR-0004).
 */
function readPages(l: Ll2Launch, ctx: NormalizeContext): { pages: Map<string, Listed>; reported: Set<string> } {
  const { settings, counts } = ctx;
  const raw = l.raw;
  const pages = new Map<string, Listed>();
  const reported = new Set<string>();

  const add = (field: string, value: unknown, name: unknown, title: string | null = null) => {
    const url = str(value)?.trim();
    if (!url) return;
    const u = httpsUrl(url);
    if (!u) return void counts.linksNotHttps++;
    if (isSocial(u, settings)) return void counts.linksSocial++;
    const page = pages.get(pageKey(u)) ?? { url, title: null, names: new Map<string, string | null>() };
    page.title ??= title;
    if (!page.names.has(field)) page.names.set(field, str(name)?.trim() ?? null);
    pages.set(pageKey(u), page);
  };

  if (Array.isArray(raw.info_urls)) {
    reported.add("info_urls");
    for (const info of raw.info_urls) {
      if (!isObj(info)) continue;
      const type = isObj(info.type) ? str(info.type.name) : null;
      if (type && settings.referenceLinkTypes.includes(type)) add("info_urls", info.url, l.name, str(info.title));
      else if (str(info.url)) counts.linksUnlistedType++;
    }
  }
  for (const { path, keys, find } of OBJECTS) {
    const found = find(raw);
    const objects = Array.isArray(found) ? found.filter(isObj) : isObj(found) ? [found] : null;
    if (!objects) continue;
    for (const key of keys) {
      const field = `${path}.${key}`;
      if (objects.every((o) => key in o)) reported.add(field);
      for (const o of objects) add(field, o[key], str(o.full_name) ?? o.name);
    }
  }
  return { pages, reported };
}

/** What to record about a page: from this response, keeping what earlier ones said that it does not. */
function detailsOf(page: Listed, stored?: AssertedReference): ReferenceDetails {
  const fields = new Set([...(stored?.fields ?? []), ...page.names.keys()]);
  const [field, { about, kind }] = [...FIELDS].find(([f]) => fields.has(f))!;
  return {
    title: page.title ?? stored?.title ?? null,
    kind,
    about,
    aboutName: page.names.get(field) ?? (stored?.about === about ? stored.aboutName : null),
  };
}

const sameDetails = (a: ReferenceDetails, b: ReferenceDetails) =>
  a.title === b.title && a.kind === b.kind && a.about === b.about && a.aboutName === b.aboutName;

export const references: Normalizer = {
  name: "references",
  async normalizePage(launches, ctx) {
    const { db } = ctx;
    const held = await liveLaunchesForSources(db, launches.map((l) => l.id));
    const ids = [...held.values()].map((l) => l.id);
    const scrubbed = await scrubbedAmong(db, ids);
    const asserted = await referencesAssertedBy(db, ids, SOURCE_NAME);

    // Once per Launch, so a launch object repeated in a response is not attached twice.
    for (const l of new Map(launches.map((l) => [l.id, l])).values()) {
      const launch = held.get(l.id);
      // A scrubbed try's References stay as they were; the next try gets its own (ADR-0004).
      if (!launch || scrubbed.has(launch.id) || launch.status === "Scrubbed") continue;

      const { pages, reported } = readPages(l, ctx);
      const stored = new Map((asserted.get(launch.id) ?? []).map((r) => [pageKey(new URL(r.url)), r]));
      const prov = ll2Assertion(ctx, l.url);

      for (const [key, page] of pages) {
        const old = stored.get(key);
        stored.delete(key);
        const details = detailsOf(page, old);
        if (!old) {
          const { id } = await recordAssertion(db, { type: "reference", url: page.url, ...details }, prov);
          await attach(db, { type: "launch", id: launch.id }, { type: "reference", id }, prov, [...page.names.keys()]);
          continue;
        }
        await addAttachmentFields(db, old.attachmentId, [...page.names.keys()].filter((f) => !old.fields.includes(f)));
        if (!sameDetails(old, details)) await updateReference(db, old.referenceId, details, prov);
      }

      // What is left in `stored` this response did not list. Only a `detailed` response withdraws,
      // and only when it speaks for every field the page came from (ADR-0006).
      if (l.raw.response_mode !== "detailed") continue;
      for (const gone of stored.values()) {
        if (gone.fields.length > 0 && gone.fields.every((f) => reported.has(f))) {
          await withdrawAttachment(db, gone.attachmentId, prov);
        }
      }
    }
  },
};
