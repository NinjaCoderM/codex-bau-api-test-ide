import { expect, test, type Page, type Request } from '@playwright/test';

function editorInput(page: Page) {
  return page.getByRole('region', { name: 'DSL-Editor' }).getByRole('textbox');
}

async function replaceDsl(page: Page, text: string) {
  const input = editorInput(page);
  await input.press('ControlOrMeta+a');
  await input.evaluate((element, source) => {
    const clipboardData = new DataTransfer();
    clipboardData.setData('text/plain', source);
    element.dispatchEvent(new ClipboardEvent('paste', { clipboardData, bubbles: true, cancelable: true }));
  }, text);
}

function analyzes(request: Request, projectId: string, text?: string) {
  if (new URL(request.url()).pathname !== '/api/analyze') return false;
  const body = request.postDataJSON();
  return body.projectId === projectId && (text === undefined || body.text === text);
}

test('Beispieltests bestehen und zeigen den erwarteten HTTP-500-Renderfehler', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('button', { name: 'Run', exact: true }).click();

  const result = page.getByRole('region', { name: 'Testergebnis' });
  await expect(result.locator('.test > summary').filter({ hasText: 'Freigegebenes Baudokument öffnen' }))
    .toContainText('PASSED');

  const renderError = result.locator('.test').filter({ hasText: 'Renderfehler nach Freigabe reproduzieren' });
  await expect(renderError.locator(':scope > summary')).toContainText('PASSED');
  const readStep = renderError.locator('.step').filter({ hasText: 'getPublishedDocument' });
  await readStep.locator('summary').click();
  await expect(readStep.getByText(/HTTP 500/)).toBeVisible();
  await expect(readStep.getByText(/DOCUMENT_RENDER_ERROR/)).toBeVisible();
});

test('DSL-Fehler sperrt Run und die Fehlermeldung fokussiert den Editor', async ({ page }) => {
  await page.goto('/');
  await replaceDsl(page, [
    'test "Schreibrecht prüfen":',
    '    saveDraft role="ErrorFall" documentId="10000000-0000-4000-8000-000000000001" internalComment="Sperrtest"',
  ].join('\n'));

  const errors = page.getByRole('list', { name: 'DSL-Fehler' });
  const denied = errors.getByRole('button', { name: /Schreibrecht für internalComment fehlt/ });
  await expect(denied).toBeVisible();
  await expect(page.getByRole('button', { name: 'Run', exact: true })).toBeDisabled();
  await denied.click();
  await expect(editorInput(page)).toBeFocused();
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

test('Editor-Tabs behalten ihren jeweiligen DSL-Text', async ({ page }) => {
  await page.route('**/api/analyze', route => route.fulfill({ json: { dslErrors: [] } }));
  await page.goto('/');

  const tabs = page.getByRole('navigation', { name: 'Editor-Tabs' });
  const firstText = 'test "Erster Tab":';
  const secondText = 'test "Zweiter Tab":';
  await replaceDsl(page, firstText);
  await tabs.getByRole('button', { name: 'Neuer Tab' }).click();
  await replaceDsl(page, secondText);

  const firstAnalysis = page.waitForRequest(request => analyzes(request, 'document', firstText));
  await tabs.getByRole('button', { name: 'Beispieltests' }).click();
  await firstAnalysis;
  await expect(tabs.getByRole('button', { name: 'Beispieltests' })).toHaveAttribute('aria-current', 'true');

  const secondAnalysis = page.waitForRequest(request => analyzes(request, 'document', secondText));
  await tabs.getByRole('button', { name: 'Test 2', exact: true }).click();
  await secondAnalysis;
  await expect(tabs.getByRole('button', { name: 'Test 2', exact: true })).toHaveAttribute('aria-current', 'true');
});

test('Eine verspätete Analyse des vorigen Projekts überschreibt die aktuelle Diagnose nicht', async ({ page }) => {
  await page.route('**/api/projects', route => route.fulfill({ json: {
    projects: [
      { projectId: 'document', displayName: 'Baudokumente' },
      { projectId: 'other', displayName: 'Zweites Projekt' },
    ],
  } }));
  let releasePrevious!: () => void;
  const previousReply = new Promise<void>(resolve => { releasePrevious = resolve; });

  await page.route('**/api/analyze', async route => {
    const isPrevious = analyzes(route.request(), 'document');
    if (isPrevious) await previousReply;
    await route.fulfill({ json: { dslErrors: [{
      code: 'TEST_DIAGNOSTIC',
      message: isPrevious ? 'Diagnose für das vorige Projekt' : 'Diagnose für das aktuelle Projekt',
      range: { startLineNumber: 1, startColumn: 1, endLineNumber: 1, endColumn: 5 },
    }] } });
  });

  try {
    const previousAnalysis = page.waitForRequest(request => analyzes(request, 'document'));
    await page.goto('/');
    const previous = await previousAnalysis;
    await page.getByLabel('Projekt', { exact: true }).selectOption('other');
    const errors = page.getByRole('list', { name: 'DSL-Fehler' });
    await expect(errors).toContainText('Diagnose für das aktuelle Projekt');

    releasePrevious();
    const response = await previous.response();
    await response?.finished();
    await expect(errors).toContainText('Diagnose für das aktuelle Projekt');
    await expect(errors).not.toContainText('Diagnose für das vorige Projekt');
  } finally {
    releasePrevious();
  }
});
