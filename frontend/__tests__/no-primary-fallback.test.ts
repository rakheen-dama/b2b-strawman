import { describe, expect, it } from "vitest";
import { readSourceTree } from "./helpers/source-scan";

// Phase 95 679B (ADR-405, §20.8.4, HB-1): no screen picks "the primary, else the first" trust account
// on its own. The account in view comes from `resolveTrustAccount` (the server's `isDefault`), so a
// screen never silently shows, or posts to, another account than the one it names. The whole text of
// each file is scanned (comments count; a match may span lines).

const SCAN_ROOTS = [
  "app/(app)/org/[slug]/trust-accounting",
  "app/(app)/org/[slug]/clients",
  "app/(app)/org/[slug]/matters",
  "components/trust",
  "components/dashboard",
];

// From `isPrimary` to the end of the call that tests it, over lines and balanced calls
const PRIMARY_CALL = String.raw`\bisPrimary\b[^;()]*(?:\([^;()]*\)[^;()]*)*\)(?:\s*\))*`;

// What may follow it before the fallback: .id, ?.id, .filter(Boolean), .pop(), !
const CHAIN = String.raw`(?:\s*[?!]?\.\w+(?:\([^;()]*\))?)*`;

const PATTERNS = [
  // … ?? accounts[0], … || accounts.at(0)
  /(?:\?\?|\|\|)\s*[\w.?!]+(?:\[0\]|\.at\(0\))/g,
  // .find((a) => a.isPrimary) ?? accounts, .find(…)?.id || …; a literal there picks no account
  new RegExp(
    PRIMARY_CALL + CHAIN + String.raw`\s*(?:\?\?|\|\|)(?!\s*(?:null|false|true|undefined)\b)`,
    "g"
  ),
  // .filter((a) => a.isPrimary)[0], .at(0)
  new RegExp(PRIMARY_CALL + CHAIN + String.raw`\s*!?(?:(?:\?\.)?\[0\]|\??\.at\(0\))`, "g"),
  // primaryAccount(accounts)
  /primaryAccount\(/g,
];

/** Goes when its slice does; an entry that no longer matches fails. */
const ALLOW: { file: string; until: string }[] = [];

function fallbacks(rel: string, text: string): { file: string; hit: string }[] {
  return PATTERNS.flatMap((pattern) =>
    [...text.matchAll(pattern)].map((match) => ({
      file: rel,
      hit: `${rel}:${text.slice(0, match.index).split("\n").length}: ${match[0].replace(/\s+/g, " ")}`,
    }))
  );
}

const sourceFiles = readSourceTree(SCAN_ROOTS);
const hits = sourceFiles.flatMap((f) => fallbacks(f.rel, f.text));

describe("no primary-or-first trust account fallback (Phase 95 679B, HB-1)", () => {
  it.each([
    ["const a = accounts.find((x) => x.id === id) ?? accounts[0];"],
    ["const a = banking.find((x) => x.isPrimary) ?? banking[0];"],
    [
      'const id =\n  accounts?.find((x) => x.isPrimary && x.status === "ACTIVE")?.id ??\n  accounts?.[0]?.id;',
    ],
    ["const a = list.find((x) => x.isPrimary) ?? accts;"],
    ["const a = primaryAccount(accounts);"],
    ["const a = accounts.find((x) => x.id === id) || accounts[0];"],
    ["const a = accounts.find((x) => x.id === id) ?? accounts.at(0);"],
    ["const a = accounts.find((x) => x.id === id) ||\n  accounts?.at(0);"],
    ["const a = accounts.find((x) => x.isPrimary) || accts;"],
    [
      "const a =\n  accounts.find(\n    (x) => x.isPrimary &&\n      isOpen(x)\n  ) ??\n  fallback(accounts);",
    ],
    ["const a = accounts.find((x) => x.isPrimary)?.id ||\n  other;"],
    ["const a = (accounts.find((x) => (x.isPrimary))) ?? accts;"],
    ["const a = accounts.filter((x) => x.isPrimary)[0];"],
    ["const a = accounts\n  .filter(\n    (x) => x.isPrimary\n  )\n  .at(0);"],
    ["const a = accounts?.filter((x) => x.isPrimary)?.[0];"],
    ["const a = accounts.filter((x) => x.isPrimary).pop() ?? f(accounts);"],
    ["const a = accounts.filter((x) => x.isPrimary).filter(isOpen)[0];"],
  ])("detects %s", (source) => {
    expect(fallbacks("s.ts", source)).not.toEqual([]);
  });

  it.each([
    ["const payload = { isPrimary: values.isPrimary ?? false };"],
    ["const has = accounts?.some((a) => a.isPrimary) ?? false;"],
    ["const primary = accounts.find((a) => a.isPrimary) ?? null;"],
    ["const primary = accounts.find((a) => a.isPrimary)?.id ?? undefined;"],
    ["const account = accounts.find((a) => a.isDefault) ?? null;"],
    ["const has = accounts.some((a) => a.isPrimary) || false;"],
    ["const show = account.isPrimary && canEdit;\nconst b = first() ?? second;"],
    ["<p>{a.isPrimary && <Badge />}</p>\n<p>{name() ?? label}</p>"],
  ])("leaves %s", (source) => {
    expect(fallbacks("s.ts", source)).toEqual([]);
  });

  it("scans the real source tree", () => {
    expect(sourceFiles.length).toBeGreaterThan(100);
    const files = new Set(sourceFiles.map((f) => f.rel));
    expect(files).toContain("app/(app)/org/[slug]/trust-accounting/transactions/page.tsx");
    expect(files).toContain("components/trust/TrustBalanceCard.tsx");
  });

  it("no fallback outside the allow-list", () => {
    const allowed = new Set(ALLOW.map((entry) => entry.file));
    expect(hits.filter((h) => !allowed.has(h.file)).map((h) => h.hit)).toEqual([]);
  });

  it("every allow-list entry still matches", () => {
    const live = new Set(hits.map((h) => h.file));
    expect(ALLOW.filter((entry) => !live.has(entry.file))).toEqual([]);
  });
});
