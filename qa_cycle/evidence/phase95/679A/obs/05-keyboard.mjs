import { note, openLog, eq, state, results, FE } from "./lib.mjs"; import { launch, login, txt, consoleLog } from "./browser.mjs";
openLog("05-keyboard.log"); const { A, B } = state.get(); const D = `${FE}/org/e2e-test-org/trust-accounting`;
await launch(); const p = await login("Alice (Owner)"); await p.waitForLoadState("networkidle");
await p.goto(D); await p.getByTestId("trust-account-switcher").waitFor(); await p.waitForLoadState("networkidle"); await p.waitForTimeout(800);
const sw = p.getByTestId("trust-account-switcher"); const act = () => p.evaluate(() => document.activeElement.getAttribute("role") + ":" + document.activeElement.innerText.replace(/\n/g, "|").slice(0, 60));
await sw.focus(); note("focus " + await act()); await p.keyboard.press("Enter"); await p.getByRole("option").first().waitFor(); await p.waitForTimeout(400); note("open " + await act());
await p.keyboard.press("ArrowDown"); await p.waitForTimeout(200); note("down " + await act()); await p.keyboard.press("Enter"); await p.waitForURL(/account=/, { timeout: 10000 }).catch(() => {});
eq("8k", "keyboard: Enter, Down, Enter switches to B", p.url(), `${D}?account=${B.id}`); await p.waitForTimeout(800); note("after " + await act());
// Tab reaches the switcher, typeahead
await p.keyboard.press("Enter"); await p.getByRole("option").first().waitFor(); await p.waitForTimeout(400); await p.keyboard.type("Math"); await p.waitForTimeout(300); await p.keyboard.press("Enter"); await p.waitForTimeout(1500);
eq("8l", "typeahead back to A, focus stays on the trigger", [p.url(), await act()], [`${D}?account=${A.id}`, "combobox:Mathebula & Partners Trust Account · ••••6789"]);
note(consoleLog.join("\n")); process.exit(0);
