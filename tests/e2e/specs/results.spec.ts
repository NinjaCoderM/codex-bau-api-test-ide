import { expect, test } from '@playwright/test';
import { replaceDsl } from '../support/dsl-editor';

test('Beispieltests bestehen und zeigen den erwarteten HTTP-500-Renderfehler', async ({ page }) => {
  await page.goto('/');
  const result = page.getByRole('region', { name: 'Testergebnis' });
  await expect(result.getByText('Noch kein Testlauf.')).toBeVisible();

  await page.getByRole('button', { name: 'Run', exact: true }).click();

  await expect(result.locator('.test > summary').filter({ hasText: 'Freigegebenes Baudokument öffnen' }))
    .toContainText('PASSED');

  const renderError = result.locator('.test').filter({ hasText: 'Renderfehler nach Freigabe reproduzieren' });
  await expect(renderError.locator(':scope > summary')).toContainText('PASSED');
  const readStep = renderError.locator('.step').filter({ hasText: 'getPublishedDocument' });
  await readStep.locator('summary').click();
  await expect(readStep.getByText(/HTTP 500/)).toBeVisible();
  await expect(readStep.getByText(/DOCUMENT_RENDER_ERROR/)).toBeVisible();
});

test('Abweichender Sollwert zeigt den Fehler und überspringt abhängige Aktionen', async ({ page }) => {
  await page.goto('/');
  await replaceDsl(page, [
    'test "Abbruch nach Sollwertfehler":',
    '    init role="Sachbearbeiter" projectName="Baustelle Nord" contractor="Muster Bau GmbH" remVar="docId"',
    '        saveDraft role="Sachbearbeiter" documentId="${docId}" description="Rohbau abgeschlossen"',
    '            expect description="Falscher Wert"',
    '        approve role="Sachbearbeiter" documentId="${docId}"',
    '        read role="Administrator" documentId="${docId}"',
  ].join('\n'));
  await page.getByRole('button', { name: 'Run', exact: true }).click();

  const result = page.getByRole('region', { name: 'Testergebnis' });
  await expect(result.getByText(/erwartet.*Falscher Wert.*erhalten.*Rohbau abgeschlossen/)).toBeVisible();
  for (const action of ['approve', 'read']) {
    await expect(result.locator('.action > summary').filter({
      has: page.getByText(action, { exact: true }),
    })).toContainText('SKIPPED');
  }
});
