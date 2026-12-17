import { expect, test } from '@playwright/test';
import { replaceDsl } from '../support/dsl-editor';
import { analyzes } from '../support/engine-api';

test('Editor-Tabs behalten ihren jeweiligen DSL-Text', async ({ page }) => {
  await page.route('**/api/analyze', route => route.fulfill({ json: { dslErrors: [] } }));
  await page.goto('/');

  const tabs = page.getByRole('navigation', { name: 'Editor-Tabs' });
  const examplesTab = tabs.getByRole('button', { name: 'Beispieltests' });
  const secondTab = tabs.getByRole('button', { name: 'Test 2', exact: true });
  const firstText = 'test "Erster Tab":';
  const secondText = 'test "Zweiter Tab":';
  await replaceDsl(page, firstText);
  await tabs.getByRole('button', { name: 'Neuer Tab' }).click();
  await expect(secondTab).toHaveAttribute('aria-current', 'true');
  await replaceDsl(page, secondText);

  const firstAnalysis = page.waitForRequest(request => analyzes(request, 'document', firstText));
  await examplesTab.click();
  await firstAnalysis;
  await expect(examplesTab).toHaveAttribute('aria-current', 'true');
  await expect(secondTab).toHaveAttribute('aria-current', 'false');

  const secondAnalysis = page.waitForRequest(request => analyzes(request, 'document', secondText));
  await secondTab.click();
  await secondAnalysis;
  await expect(secondTab).toHaveAttribute('aria-current', 'true');
  await expect(examplesTab).toHaveAttribute('aria-current', 'false');
});
