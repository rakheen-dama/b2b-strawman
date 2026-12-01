import { launch, login, openTab, shot } from "./browser.mjs";
const b = await launch(); const p = await login("Alice (Owner)", { colorScheme: "dark" });
await p.evaluate(() => localStorage.setItem("theme", "dark")); await openTab(p); await p.evaluate(() => document.documentElement.classList.add("dark"));
await p.getByRole("switch", { name: "Show closed accounts", exact: true }).click(); await p.waitForTimeout(2000); await shot(p, "19-list-dark.png"); await b.close();
