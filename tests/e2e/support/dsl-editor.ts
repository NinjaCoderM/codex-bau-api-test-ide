import type { Page } from '@playwright/test';

export function editorInput(page: Page) {
  return page.getByRole('region', { name: 'DSL-Editor' }).getByRole('textbox');
}

export async function replaceDsl(page: Page, text: string) {
  const input = editorInput(page);
  await input.press('ControlOrMeta+a');
  await input.evaluate((element, source) => {
    const clipboardData = new DataTransfer();
    clipboardData.setData('text/plain', source);
    element.dispatchEvent(new ClipboardEvent('paste', { clipboardData, bubbles: true, cancelable: true }));
  }, text);
}
