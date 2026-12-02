async (page) => {
  const out = [];
  await page.goto('http://localhost:3001/org/e2e-test-org/trust-accounting/reconciliation/new?account=a2e70c23-efbe-4a82-8396-594459b601de');
  await page.waitForLoadState('networkidle');
  const m = page.locator('main');
  out.push('account: ' + (await m.getByRole('combobox').first().innerText()));
  await m.locator('input[type=date]').fill('2026-11-30');
  await m.getByRole('button', {name:'Next'}).click();
  await page.waitForTimeout(1500);
  await m.locator('input[type=file]').setInputFiles('/Users/rakheendama/Projects/2026/b2b-strawman/.playwright-mcp/683B/10-statement-B-nov.csv');
  await page.waitForTimeout(2000);
  await m.getByRole('button', {name:'Next'}).click();
  await page.waitForTimeout(2000);
  await m.getByRole('button', {name:'Run Auto-Match'}).click();
  await page.waitForTimeout(2500);
  await m.getByRole('button', {name:'Review Matches'}).click();
  await page.waitForTimeout(2500);
  const rev = await m.innerText();
  out.push('REVIEW: ' + rev.slice(rev.indexOf('As at')).slice(0, 1400));
  await page.screenshot({fullPage:true, path:'/Users/rakheendama/Projects/2026/b2b-strawman/.playwright-mcp/683B/12-B-nov-reconciliation-review.png'});
  await m.getByRole('button', {name:'Complete Reconciliation'}).click();
  await page.waitForTimeout(3000);
  const toasts = await page.locator('[data-sonner-toast]').allInnerTexts();
  const done = await m.innerText();
  out.push('DONE: ' + done.slice(done.indexOf('Reconciliation Complete')).slice(0, 700));
  out.push('TOASTS: ' + JSON.stringify(toasts));
  await page.screenshot({fullPage:true, path:'/Users/rakheendama/Projects/2026/b2b-strawman/.playwright-mcp/683B/12-B-nov-reconciliation-complete.png'});
  return out.join('\n');
}
