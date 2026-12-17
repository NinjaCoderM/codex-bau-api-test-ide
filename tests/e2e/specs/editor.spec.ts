import { expect, test } from '@playwright/test';
import { editorInput, replaceDsl } from '../support/dsl-editor';
import { analyzes } from '../support/engine-api';

test('Autovervollständigung ersetzt den eingegebenen Präfix', async ({ page }) => {
  await page.goto('/');
  const prefix = 'test "Vorschlag":\n    saveDraft role="Sachbearbeiter" ';
  await replaceDsl(page, prefix + 'int');
  await editorInput(page).press('Control+Space');

  const suggestion = page.getByRole('option', { name: /^internalComment\b/ });
  await expect(suggestion).toBeVisible();
  const updated = page.waitForRequest(request => analyzes(request, 'document', prefix + 'internalComment='));
  await editorInput(page).press('Enter');
  await updated;
});
