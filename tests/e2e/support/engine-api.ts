import type { Request } from '@playwright/test';

export function analyzes(request: Request, projectId: string, text?: string) {
  if (new URL(request.url()).pathname !== '/api/analyze') return false;
  const body = request.postDataJSON();
  return body.projectId === projectId && (text === undefined || body.text === text);
}
