async (page) => {
  await page.goto('http://localhost:3001/org/e2e-test-org/trust-accounting/transactions?account=ed66bee8-65cc-428f-9b5d-84c23ec407bd');
  await page.waitForLoadState('networkidle');
  await page.getByRole('button', {name:'Record Transaction'}).click();
  await page.getByRole('menuitem', {name:'Record Deposit'}).click();
  const d = page.locator('[role=dialog]').first(); await d.waitFor(); await page.waitForTimeout(800);
  const into = (await d.innerText()).split('\n').filter(Boolean)[1];
  await d.getByRole('combobox').nth(0).click(); await page.waitForTimeout(400);
  await page.getByRole('option', {name:/Acme Corp/}).first().click(); await page.waitForTimeout(800);
  await d.getByRole('combobox').nth(1).click(); await page.waitForTimeout(400);
  await page.locator('[role=option]').first().click();
  await d.locator('input[name=amount]').fill('400');
  await d.locator('input[name=reference]').fill('OBS683B-A-OCT-LATE');
  await d.locator('input[name=transactionDate]').fill('2026-10-25');
  await d.getByRole('button', {name:'Record Deposit'}).click();
  await page.waitForTimeout(2500);
  return into + ' dialogsOpen=' + (await page.locator('[role=dialog]').count()) + ' ' + (await page.locator('main').innerText()).match(/\d+ transactions? found/);
}
