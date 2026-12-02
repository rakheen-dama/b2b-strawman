// On M: Settings -> Templates -> Clone & Customize of both legal-za statements; a second firm provisioned on M.
import { sql, psql, S, note, openLog, FE } from "./lib.mjs"; import { launch, login, shot } from "./browser.mjs"; import * as K from "./common.mjs";
openLog("03-clone-M.txt"); await launch(); const p = await login("Alice (Owner)");
await p.goto(`${FE}/org/e2e-test-org/settings/templates`); await K.settle(p); await p.waitForTimeout(1500);
for (const name of ["Statement of Account", "Client Trust Statement"]) {
  const before = sql(`select count(*) from ${S}.document_templates`);
  const row = p.locator("tr, li, [data-slot=card]").filter({ hasText: name }).first(); note("row: " + K.flat(await row.innerText()).slice(0, 200));
  await row.locator('button[aria-haspopup="menu"]').first().click(); note("menu " + JSON.stringify(await p.getByRole("menuitem").allInnerTexts()));
  await p.getByRole("menuitem", { name: /Clone/ }).click(); await p.waitForTimeout(800); const dlg = p.getByRole("dialog"); if (await dlg.count()) { note("dialog " + K.flat(await dlg.innerText())); await dlg.getByRole("button", { name: /Clone/ }).click(); } await p.waitForTimeout(2500); note(`templates ${before} -> ${sql(`select count(*) from ${S}.document_templates`)} url ${p.url()}`);
  await p.goto(`${FE}/org/e2e-test-org/settings/templates`); await K.settle(p); await p.waitForTimeout(1500);
}
psql(`select id, slug, name, source, source_template_id, content_hash, md5(content::text), active from ${S}.document_templates where slug like '%statement%'`);
const r = await fetch("http://localhost:8081/internal/orgs/provision", { method: "POST", headers: { "Content-Type": "application/json", "X-API-KEY": "e2e-test-api-key" }, body: JSON.stringify({ clerkOrgId: "obs-foreign-681b", orgName: "Obs Foreign 681B", verticalProfile: "legal-za" }) }); note("foreign provision " + r.status);
process.exit(0);
