import { expect, test } from '@playwright/test';
import { editorInput, replaceDsl } from '../support/dsl-editor';
import { analyzes } from '../support/engine-api';

test('DSL-Fehler sperrt Run und ein Klick markiert die Fundstelle', async ({ page }) => {
  await page.goto('/');
  const action = '    saveDraft role="ErrorFall" documentId="10000000-0000-4000-8000-000000000001" ';
  const prefix = 'test "Schreibrecht prüfen":\n' + action;
  await replaceDsl(page, prefix + 'internalComment="Sperrtest"');

  const errors = page.getByRole('list', { name: 'DSL-Fehler' });
  const run = page.getByRole('button', { name: 'Run', exact: true });
  const denied = errors.getByRole('button', {
    name: 'Zeile 2, Spalte ' + (action.length + 1) + ' · Schreibrecht für internalComment fehlt.',
  });
  await expect(denied).toBeVisible();
  await expect(run).toBeDisabled();
  await denied.click();
  await expect(editorInput(page)).toBeFocused();

  const replacement = 'description="Rohbau abgeschlossen"';
  const updated = page.waitForRequest(request => analyzes(request, 'document', prefix + replacement));
  await page.keyboard.insertText(replacement);
  await updated;
  await expect(errors).toHaveCount(0);
  await expect(run).toBeEnabled();
});
