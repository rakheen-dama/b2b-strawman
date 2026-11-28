// Re-checks the digest email captured by obs-digest.cjs (raw/digest-email.html, Mailpit message in
// obs-digest.json) with a corrected section parser. The OBS run split the HTML on the bare words
// "Upcoming deadlines", which first match the template comment `<!-- Upcoming deadlines -->`, so it
// read an empty section: the "listed" check failed and the two "not listed" checks passed
// vacuously. The trigger is not re-run: the run stamped digest_last_sent_at, so a second run on the
// same stack could be skipped by the BIWEEKLY window, and the fixtures are already restored.
// This script reads local files only and also re-fetches the same message from Mailpit when the
// stack is still up, to confirm the stored HTML is that message.
const path = require("path");
const fs = require("fs");

const OUT = path.resolve(__dirname, "..");
const o = JSON.parse(fs.readFileSync(path.join(OUT, "obs-digest.json"), "utf8"));
const html = fs.readFileSync(path.join(OUT, "raw", "digest-email.html"), "utf8");
const byKey = Object.fromEntries(o.journal.map((j) => [j.key, j]));
const L = byKey["L-open"];
const H = byKey["H-heard"];
const C = byKey["C-cancelled"];

(async () => {
  const checks = [];
  const check = (name, ok, detail) => checks.push({ name, ok: !!ok, detail });
  const section = (html.split(">Upcoming deadlines</h3>")[1] || "").split("<!-- CTA -->")[0];
  const text = section.replace(/<[^>]+>/g, " ").replace(/&mdash;/g, "—").replace(/&rarr;/g, "→").replace(/\s+/g, " ").trim();
  const rows = [...section.matchAll(/<tr>([\s\S]*?)<\/tr>/g)].map((m) => m[1].replace(/<[^>]+>/g, " ").replace(/\s+/g, " ").trim());
  check("the email has an Upcoming deadlines section", section.length > 0, null);
  check("the section has exactly one row", rows.length === 1, rows);
  check("that row is the open +4 hearing (L) with its date", rows.length === 1 && rows[0].includes(L.courtName) && rows[0].includes(L.date), rows);
  check("the HEARD +6 hearing (H) appears nowhere in the email", !html.includes(H.courtName), H.courtName);
  check("the CANCELLED +7 hearing (C) appears nowhere in the email", !html.includes(C.courtName), C.courtName);
  let mailpitMatch = "not checked (stack down)";
  try {
    const r = await fetch(`http://localhost:8026/api/v1/message/${o.mail.id}`);
    if (r.ok) mailpitMatch = (await r.json()).HTML === html;
  } catch {}
  check("stored HTML is the Mailpit message (when the stack is up)", mailpitMatch !== false, mailpitMatch);
  o.recheck = {
    at: new Date().toISOString(),
    why: "OBS run parser split on the template comment `<!-- Upcoming deadlines -->`; re-checked the stored email with the heading-based parser",
    mailId: o.mail.id,
    upcomingSectionText: text,
    upcomingRows: rows,
    checks,
    allChecksPass: checks.every((c) => c.ok),
  };
  fs.writeFileSync(path.join(OUT, "obs-digest.json"), JSON.stringify(o, null, 2));
  console.log(JSON.stringify(o.recheck, null, 2));
  process.exitCode = o.recheck.allChecksPass ? 0 : 1;
})();
