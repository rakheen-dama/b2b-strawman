import path from "node:path"; import { fileURLToPath } from "node:url";
import { DIR, FE, note, check } from "./lib.mjs";
const { chromium } = await import("/Users/rakheendama/Projects/2026/b2b-strawman/frontend/node_modules/@playwright/test/index.mjs");
export const consoleLog = [];
let browser;
export async function launch() { return (browser = await chromium.launch()); }
export async function login(label, opts = {}) {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 720 }, locale: "en-ZA", timezoneId: "Africa/Johannesburg", ...opts });
  const page = await ctx.newPage();
  page.on("console", (m) => { if (["error", "warning"].includes(m.type())) consoleLog.push(`[${label}] ${m.type()} ${m.text().slice(0, 400)} @ ${page.url()}`); });
  page.on("pageerror", (e) => consoleLog.push(`[${label}] pageerror ${e.message.slice(0, 400)} @ ${page.url()}`));
  page.on("response", (r) => { if (r.status() >= 400) consoleLog.push(`[${label}] http ${r.status()} ${r.request().method()} ${r.url()} @ ${page.url()}`); });
  await page.goto(`${FE}/mock-login`);
  await page.getByLabel("Select User").selectOption({ label });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });
  return page;
}
export const TAB = `${FE}/org/e2e-test-org/settings/fees?tab=trust-accounting`;
export async function openTab(page) { await page.goto(TAB); await page.getByTestId("trust-accounts-section").waitFor({ timeout: 60000 }); await page.waitForLoadState("networkidle"); }
export const shot = (page, n) => page.screenshot({ path: n.startsWith("/") ? n : path.join(DIR, n) });
/** Every footer button of the dialog inside the 1280x720 viewport. */
export async function fits(page, id, dialog) {
  const vp = page.viewportSize(); const out = [];
  await page.waitForTimeout(300);
  const bb = await dialog.boundingBox();
  for (const b of await dialog.locator('[data-slot$="dialog-footer"] button').all()) { const r = await b.boundingBox(); out.push([await b.innerText(), Math.round(r.y), Math.round(r.y + r.height)]); }
  const sc = await dialog.evaluate((e) => [e.scrollHeight, e.clientHeight]);
  check(id, "dialog inside 1280x720, footer buttons in the viewport", bb.y >= 0 && bb.y + bb.height <= vp.height && out.length > 0 && out.every(([, t, e]) => t >= 0 && e <= vp.height),
    `dialog y ${Math.round(bb.y)}..${Math.round(bb.y + bb.height)} scroll/client ${sc.join("/")} footer ${JSON.stringify(out)}`);
}
export const txt = async (l) => (await l.innerText()).trim();
export const rows = (page) => page.locator('[data-testid="trust-accounts-list"] > li').evaluateAll((els) => els.map((e) => e.innerText.replace(/\s*\n+\s*/g, " | ")));
