import fs from "node:fs"; import path from "node:path";
import { sql, S, note, openLog, check, eq, state, primaries, results, DIR } from "./lib.mjs";
import { launch, login, openTab, shot, fits, txt, rows, consoleLog } from "./browser.mjs";
openLog("03-browser-1.log");
const st = state.get(); const { A, B, C, E, I } = st;
const L = { A: "Mathebula & Partners Trust Account · ••••6789", B: "Obs B Trust · ••••2222", C: "Obs C Section 86 · ••••3333", E: "Obs E Offset · ••••5555", I: "Obs I Investment · ••••4444" };
const b = await launch();
const alice = await login("Alice (Owner)"), bob = await login("Bob (Admin)");
await openTab(alice); await openTab(bob);
note("rows: " + JSON.stringify(await rows(alice), null, 1));
await shot(alice, "01-list-alice.png");
eq("19a", "row titles in order (label)", await alice.locator('[data-testid="trust-accounts-list"] > li p.font-medium').allInnerTexts(), [L.A, L.C, L.B, L.E, L.I]);
eq("19b", "no Make primary on the primary or on the investment account", [await alice.getByTestId(`make-primary-${A.id}`).count(), await alice.getByTestId(`make-primary-${I.id}`).count(), await alice.getByTestId(`make-primary-${B.id}`).count()], [0, 0, 1]);
eq("19c", "toggle hidden while no account is closed", await alice.getByTestId("show-closed-accounts").count(), 0);

note("== (12) stale tab");
await alice.getByRole("button", { name: `Make primary ${L.B}`, exact: true }).click();
let d = alice.getByTestId("make-primary-dialog"); await d.waitFor();
eq("12a", "confirm title", await txt(d.getByRole("heading")), `Make ${L.B} the primary account?`);
eq("12b", "confirm body", await txt(d.locator('[data-slot="alert-dialog-description"]')), `Trust screens open on the primary account. This doesn't change where any money is posted. ${L.A} will no longer be primary.`);
eq("12c", "button", await txt(alice.getByTestId("make-primary-confirm")), "Make primary");
await fits(alice, "20a", d); await shot(alice, "02-make-primary-confirm.png");
await alice.getByTestId("make-primary-confirm").click(); await d.waitFor({ state: "hidden" });
await alice.getByTestId(`trust-account-row-${B.id}`).getByText("Primary", { exact: true }).waitFor();
eq("12d", "DB primary = B", primaries(), "1:Obs B Trust");
check("12e", "Bob's tab is stale (still shows A primary)", (await bob.getByTestId(`trust-account-row-${A.id}`).getByText("Primary", { exact: true }).count()) === 1);
await bob.getByRole("button", { name: `Make primary ${L.C}`, exact: true }).click();
d = bob.getByTestId("make-primary-dialog"); await d.waitFor();
check("12f", "Bob's dialog names A as the current primary", (await txt(d)).includes(`${L.A} will no longer be primary.`));
await bob.getByTestId("make-primary-confirm").click();
await bob.getByTestId("make-primary-error").waitFor({ timeout: 20000 });
note("  Bob's dialog text: " + (await txt(d)).replace(/\n+/g, " | "));
eq("12g", "message (X3 detail)", await txt(bob.getByTestId("make-primary-error")), "Someone else changed the primary trust account. Reload to see the current primary.");
check("12h", "X3 title 'The primary account has changed' on screen", (await bob.getByText("The primary account has changed").count()) > 0, `occurrences ${await bob.getByText("The primary account has changed").count()}`);
await bob.getByTestId("make-primary-dialog").getByText(`${L.B} will no longer be primary.`).waitFor({ timeout: 20000 });
check("12i", "list re-read behind the dialog; open dialog names B", true, (await txt(d)).replace(/\n+/g, " | "));
await fits(bob, "20b", d); await shot(bob, "03-stale-primary-bob.png");
eq("12j", "DB unchanged by the refusal", primaries(), "1:Obs B Trust");
await bob.getByTestId("make-primary-confirm").click(); await d.waitFor({ state: "hidden", timeout: 20000 });
await bob.getByTestId(`trust-account-row-${C.id}`).getByText("Primary", { exact: true }).waitFor();
eq("12k", "second confirm works: DB primary = C", primaries(), "1:Obs C Section 86");
note("  audit: " + sql(`select details::text from ${S}.audit_events where event_type='trust_account.primary_changed' order by occurred_at desc limit 2`));
await openTab(alice);

note("== (16) successor needed");
await alice.getByRole("button", { name: `Close ${L.C}`, exact: true }).click();
d = alice.getByTestId("close-trust-account-dialog"); await d.getByTestId("close-successor").waitFor({ timeout: 20000 });
eq("16a", "title", await txt(d.getByRole("heading")), "Choose a new primary account first");
eq("16b", "text", (await txt(d.getByTestId("close-successor"))).replace(/\s+/g, " "), "This is the primary account and 3 other banking accounts are open. Make one of them primary, then close this one.");
eq("16c", "no close button", await d.getByTestId("close-trust-account-confirm").count(), 0);
await fits(alice, "20c", d); await shot(alice, "04-close-successor.png");
await d.getByRole("button", { name: "Cancel", exact: true }).click();

note("== (14) close refused with names");
await alice.getByRole("button", { name: `Close ${L.B}`, exact: true }).click();
d = alice.getByTestId("close-trust-account-dialog"); await d.getByTestId("close-blockers").waitFor({ timeout: 20000 });
eq("14a", "title", await txt(d.getByRole("heading")), "This account can't be closed yet");
const nb = (s) => s.replace(/[  ]/g, " ");
eq("14b", "blockers verbatim, in order", (await d.locator('[data-testid^="close-blocker-"]').evaluateAll((e) => e.map((x) => [x.dataset.testid, x.textContent]))).map(([k, t]) => [k, nb(t)]), [
  ["close-blocker-CLIENT_BALANCES", "3 clients still hold money on this account: Acme Corp, bee Estates, Zed Naidoo. Each client ledger must be zero."],
  ["close-blocker-INVESTMENTS_HELD", "1 investment placed from or held in this account hasn't been withdrawn: Standard Bank · ••••4444."],
  ["close-blocker-PENDING_APPROVALS", "2 transactions on this account are awaiting approval. Approve or reject them first."],
  ["close-blocker-DRAFT_RECONCILIATION", "A reconciliation for 30 September 2026 is in progress. Complete or discard it first."],
  ["close-blocker-UNIDENTIFIED_DEPOSITS", "1 unidentified deposit totalling R75,00 is still open. Allocate it or pay it to the Fund first."],
  ["close-blocker-CASHBOOK", "The cashbook still shows R1 825,50. It must be zero before the account closes."]]);
eq("14c", "no close button", await d.getByTestId("close-trust-account-confirm").count(), 0);
await fits(alice, "20d", d); await shot(alice, "05-close-blocked.png");
await d.getByRole("button", { name: "Cancel", exact: true }).click();

note("== (13) edit");
const openEdit = async (label) => { await alice.getByRole("button", { name: `Edit ${label}`, exact: true }).click(); const x = alice.getByTestId("edit-trust-account-dialog"); await x.waitFor(); return x; };
d = await openEdit(L.B);
eq("13a", "title / submit", [await txt(d.getByRole("heading")), await txt(d.getByTestId("edit-trust-account-save"))], ["Edit trust account", "Save changes"]);
await fits(alice, "20e", d);
const opened = d.getByLabel("Opened Date", { exact: true });
await opened.fill("2027-01-15"); await d.getByTestId("edit-trust-account-save").click(); await d.getByTestId("edit-account-error").waitFor({ timeout: 20000 });
eq("13b", "future", await txt(d.getByTestId("edit-account-error")), "The opened date can't be in the future."); await shot(alice, "06-edit-future.png");
await opened.fill("2026-09-11"); await d.getByTestId("edit-trust-account-save").click();
await d.getByText("The account has entries from").waitFor({ timeout: 20000 });
eq("13c", "after first entry", await txt(d.getByTestId("edit-account-error")), "The account has entries from 10 September 2026. The opened date can't be after the first entry."); await fits(alice, "20f", d); await shot(alice, "07-edit-first-entry.png");
await opened.fill("2026-08-20"); await d.getByLabel("Account Name", { exact: true }).fill("Obs B Trust Renamed");
await d.getByTestId("edit-trust-account-save").click(); await d.waitFor({ state: "hidden", timeout: 20000 });
await alice.getByText("Obs B Trust Renamed · ••••2222", { exact: true }).first().waitFor(); await openTab(alice);
check("13d", "name edit persists after reload", (await alice.getByText("Obs B Trust Renamed · ••••2222", { exact: true }).count()) >= 1);
eq("13e", "DB", sql(`select account_name||'|'||opened_date||'|'||account_number from ${S}.trust_accounts where id='${B.id}'`), "Obs B Trust Renamed|2026-08-20|5550002222");
note("  audit: " + sql(`select details::text from ${S}.audit_events where event_type='trust_account.updated' order by occurred_at desc limit 1`));
d = await openEdit("Obs B Trust Renamed · ••••2222");
await d.getByLabel("Account Name", { exact: true }).fill(" obs e OFFSET "); await d.getByLabel("Account Number", { exact: true }).fill("99990005555");
await d.getByTestId("duplicate-trust-account-warning").waitFor();
eq("13f", "FD-12 warning in edit", await txt(d.getByTestId("duplicate-trust-account-warning")), "Another trust account has this name and the same last four digits.");
eq("13g", "warning never blocks (save enabled)", await d.getByTestId("edit-trust-account-save").isEnabled(), true);
await fits(alice, "20g", d); await shot(alice, "08-edit-duplicate.png");
await d.getByRole("button", { name: "Cancel", exact: true }).click(); await d.waitFor({ state: "hidden" });

note("== (17) create dialog while a primary exists");
await alice.getByTestId("add-trust-account-button").click();
d = alice.getByTestId("create-trust-account-dialog"); await d.waitFor();
const box = d.getByRole("checkbox", { name: "Set as primary trust account", exact: true });
eq("17a", "box unticked when a primary exists", await box.isChecked(), false);
check("17b", "existing help text kept", (await d.getByText("The primary account is used by default for dashboards and reporting.", { exact: true }).count()) === 1);
await fits(alice, "20h", d); await shot(alice, "09-create-unticked.png");
await d.getByLabel("Account Name", { exact: true }).fill("Obs E Offset"); await d.getByLabel("Account Number", { exact: true }).fill("5550005555");
eq("17c", "FD-12 warning in create", await txt(d.getByTestId("duplicate-trust-account-warning")), "Another trust account has this name and the same last four digits.");
await d.getByTestId("trust-account-type-select").click(); await alice.getByRole("option", { name: "Investment", exact: true }).click();
eq("17d", "box absent for INVESTMENT", await box.count(), 0); await shot(alice, "10-create-investment-no-box.png");
await d.getByTestId("trust-account-type-select").click(); await alice.getByRole("option", { name: "Section 86 Trust Account", exact: true }).click();
eq("17e", "box back, unticked, for SECTION_86", await box.isChecked(), false);
note("== duplicate primary through the dialog");
await d.getByLabel("Account Name", { exact: true }).fill("Obs Dup Primary"); await d.getByLabel("Account Number", { exact: true }).fill("5550007777"); await d.getByLabel("Bank Name", { exact: true }).fill("Standard Bank"); await d.getByLabel("Branch Code", { exact: true }).fill("051001");
await box.check(); await d.getByRole("button", { name: "Create Account", exact: true }).click();
await d.locator('p[role="alert"].text-destructive, p.text-destructive[role="alert"]').first().waitFor({ timeout: 20000 });
eq("17f", "409 duplicate primary on screen (X3 detail)", await txt(d.locator('p.text-destructive[role="alert"]').first()), 'Create the account without "Set as primary", then use Make primary on it.');
check("17g", "X3 title 'This firm already has a primary trust account' on screen", (await d.getByText("This firm already has a primary trust account").count()) > 0, `occurrences ${await d.getByText("This firm already has a primary trust account").count()}`);
await d.locator('p.text-destructive[role="alert"]').first().scrollIntoViewIfNeeded(); await shot(alice, "11-create-duplicate-primary.png");
eq("17h", "no row created", sql(`select count(*) from ${S}.trust_accounts`), "5");
await d.getByRole("button", { name: "Cancel", exact: true }).click();

note("== (18) Carol");
const carol = await login("Carol (Member)");
await carol.goto((await import("./browser.mjs")).TAB); await carol.waitForLoadState("networkidle");
note("  Carol url " + carol.url() + " text: " + (await txt(carol.locator("main").last())).replace(/\n+/g, " | ").slice(0, 600));
eq("18", "Carol: no list, no actions, no Add", [await carol.getByTestId("add-trust-account-button").count(), await carol.locator('[data-testid^="edit-trust-account-"],[data-testid^="make-primary-"],[data-testid^="close-trust-account-"]').count()], [0, 0]);
await shot(carol, "12-carol.png");
fs.writeFileSync(path.join(DIR, "03-console.log"), consoleLog.join("\n") + "\n");
note("console/http entries: " + consoleLog.length + "\n" + consoleLog.join("\n"));
await b.close();
note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`);
