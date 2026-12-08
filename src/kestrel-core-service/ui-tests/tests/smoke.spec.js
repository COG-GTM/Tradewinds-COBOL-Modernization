// Kestrel Bank UI smoke: lookup -> account view -> transfer, with the legacy-console demo numbers
// (legacy-console/README.md "Demo numbers"), then the payment-interface insufficient-funds refusal.
const { test, expect } = require('@playwright/test');

test('customer lookup -> account view -> transfer -> insufficient funds', async ({ page }) => {
  await page.goto('/');
  await expect(page.locator('h1')).toHaveCount(1);
  await expect(page.locator('h1')).toHaveText('Kestrel Bank — Core Banking (Java 21)');

  await page.locator('#view-customer').getByLabel('Customer number').fill('0000000002');
  await page.getByRole('button', { name: 'Look up customer' }).click();
  const details = page.locator('#customer-details');
  await expect(details).toContainText('0000000002');
  const accounts = page.locator('#customer-accounts tr');
  await expect(accounts).toHaveCount(4);
  await expect(accounts.locator('td:first-child')).toHaveText(['00000005', '00000006', '00000007', '00000008']);

  await page.getByRole('link', { name: 'View account 00000007' }).click();
  await expect(page).toHaveURL(/#\/account\/00000007$/);
  await expect(page.locator('#account-available')).toHaveText('£311,740.02');
  await expect(page.locator('#account-actual')).toHaveText('£311,740.02');
  await expect(page.locator('#account-details')).toContainText('CURRENT');
  await expect(page.locator('#account-details')).toContainText('£100.00');

  await page.getByRole('link', { name: 'Transfer from this account' }).click();
  const transfer = page.locator('#view-transfer');
  await expect(transfer.getByLabel('From account')).toHaveValue('00000007');
  await transfer.getByLabel('To account').fill('00000006');
  await transfer.getByLabel('Amount (£)').fill('250.00');
  await transfer.getByRole('button', { name: 'Transfer' }).dblclick();
  const balances = page.locator('#transfer-balances');
  await expect(balances.locator('tr').nth(0)).toContainText('00000007 (from)');
  await expect(balances.locator('tr').nth(0)).toContainText('£311,490.02');
  await expect(balances.locator('tr').nth(1)).toContainText('00000006 (to)');
  await expect(balances.locator('tr').nth(1)).toContainText('£81,505.02');

  await page.goto('/#/account/00000007');
  await expect(page.locator('#account-available')).toHaveText('£311,490.02');
  await expect(page.locator('#account-proctran tr').first()).toContainText('TFR');

  await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: 'Debit / credit' }).click();
  const payments = page.locator('#view-payments');
  await payments.getByLabel('Account number').fill('00000006');
  await payments.getByLabel('Amount (£)').fill('100000.00');
  await payments.getByLabel('Debit', { exact: true }).check();
  await payments.getByLabel('Channel').selectOption('PAYMENT');
  await payments.getByRole('button', { name: 'Post' }).click();
  await expect(payments.getByRole('alert')).toHaveText('Insufficient funds in account 00000006');
});
