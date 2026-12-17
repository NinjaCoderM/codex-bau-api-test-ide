import { expect, test } from '@playwright/test';
import { editorInput, replaceDsl } from '../support/dsl-editor';
import { analyzes } from '../support/engine-api';

test('Editor-Tabs behalten Text und Cursorposition', async ({ page }) => {
  await page.route('**/api/analyze', route => route.fulfill({ json: { dslErrors: [] } }));
  await page.goto('/');

  const tabs = page.getByRole('navigation', { name: 'Editor-Tabs' });
  const examplesTab = tabs.getByRole('button', { name: 'Beispieltests' });
  const secondTab = tabs.getByRole('button', { name: 'Test 2', exact: true });
  const firstText = 'test "Erster Tab":';
  const secondText = 'test "Zweiter Tab":';
  await replaceDsl(page, firstText);
  const editor = editorInput(page);
  await editor.press('Home');
  await editor.press('ArrowRight');
  await tabs.getByRole('button', { name: 'Neuer Tab' }).click();
  await expect(secondTab).toHaveAttribute('aria-current', 'true');
  await replaceDsl(page, secondText);

  const firstAnalysis = page.waitForRequest(request => analyzes(request, 'document', firstText));
  await examplesTab.click();
  await firstAnalysis;
  await expect(examplesTab).toHaveAttribute('aria-current', 'true');
  await expect(secondTab).toHaveAttribute('aria-current', 'false');
  const editedFirstText = firstText.slice(0, 1) + 'x' + firstText.slice(1);
  const editedAnalysis = page.waitForRequest(request => analyzes(request, 'document', editedFirstText));
  await editor.press('x');
  await editedAnalysis;

  const secondAnalysis = page.waitForRequest(request => analyzes(request, 'document', secondText));
  await secondTab.click();
  await secondAnalysis;
  await expect(secondTab).toHaveAttribute('aria-current', 'true');
  await expect(examplesTab).toHaveAttribute('aria-current', 'false');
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

test('Ein verspäteter Testlauf erscheint nicht in einem anderen Tab', async ({ page }) => {
  await page.route('**/api/analyze', route => route.fulfill({ json: { dslErrors: [] } }));
  let releaseRun!: () => void;
  const reply = new Promise<void>(resolve => { releaseRun = resolve; });
  await page.route('**/api/run', async route => {
    await reply;
    await route.fulfill({ json: {
      status: 'PASSED',
      dslErrors: [],
      durationMs: 1,
      tests: [{ name: 'Ergebnis aus dem ersten Tab', status: 'PASSED', actions: [] }],
    } });
  });

  try {
    await page.goto('/');
    const request = page.waitForRequest('**/api/run');
    const run = page.getByRole('button', { name: 'Run', exact: true });
    await run.click();
    await request;
    await page.getByRole('button', { name: 'Neuer Tab' }).click();
    await expect(page.getByRole('button', { name: 'Test 2', exact: true })).toHaveAttribute('aria-current', 'true');

    releaseRun();
    await expect(run).toBeEnabled();
    const result = page.getByRole('region', { name: 'Testergebnis' });
    await expect(result.getByText('Noch kein Testlauf.')).toBeVisible();
    await expect(result.getByText('Ergebnis aus dem ersten Tab')).toHaveCount(0);
  } finally {
    releaseRun();
  }
});
