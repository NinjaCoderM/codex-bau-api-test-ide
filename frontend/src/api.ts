export type Project = { projectId: string; displayName: string };
export type SourcePosition = { lineNumber: number; column: number };
export type SourceRange = {
  startLineNumber: number;
  startColumn: number;
  endLineNumber: number;
  endColumn: number;
};
export type DslError = { code: string; message: string; range: SourceRange };
export type ResultStatus = 'PASSED' | 'FAILED' | 'SKIPPED';
export type StepResult = {
  id: string;
  service: string;
  operationId: string;
  status: ResultStatus;
  message?: string;
  request?: { method: string; url: string; role?: string; body?: unknown };
  response?: { status: number; body?: unknown };
  durationMs?: number;
};
export type ActionResult = {
  action: string;
  status: ResultStatus;
  message?: string;
  steps: StepResult[];
  children: ActionResult[];
};
export type RunResult = {
  status: 'INVALID' | 'PASSED' | 'FAILED';
  dslErrors: DslError[];
  durationMs: number;
  tests: { name: string; testRailID?: string; status: 'PASSED' | 'FAILED'; actions: ActionResult[] }[];
};
export type Completion = {
  label: string;
  kind: 'action' | 'parameter' | 'value' | 'variable' | 'keyword';
  insertText: string;
  range: SourceRange;
};

async function read<T>(response: Response): Promise<T> {
  const body = await response.json();
  if (!response.ok) throw new Error(body.message ?? `HTTP ${response.status}`);
  return body;
}

export async function projects(): Promise<{ projects: Project[] }> {
  return read(await fetch('/api/projects'));
}

export async function api<T>(path: "complete" | "analyze" | "run", request: unknown, signal?: AbortSignal): Promise<T> {
  return read(await fetch(`/api/${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
    signal,
  }));
}
