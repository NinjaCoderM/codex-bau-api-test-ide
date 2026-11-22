import type * as Monaco from 'monaco-editor';

export type MonacoRuntime = typeof Monaco;
type Loader = { (modules: string[], ok: () => void, fail: (error: Error) => void): void; config(options: unknown): void };

export function loadMonaco(): Promise<MonacoRuntime> {
  const runtime = window as Window & { require?: Loader; monaco?: MonacoRuntime };
  return new Promise((resolve, reject) => {
    if (runtime.monaco) { resolve(runtime.monaco); return; }
    if (!runtime.require) { reject(new Error('Monaco-Loader fehlt.')); return; }
    runtime.require.config({ paths: { vs: 'vs' } });
    runtime.require(['vs/editor/editor.main'], () => resolve(runtime.monaco!), reject);
  });
}

export function language(monaco: MonacoRuntime): Monaco.IDisposable[] {
  monaco.languages.register({ id: 'bau-dsl' });
  // Erkennt Textmuster und färbt sie über die Token-Kategorien des Themes ein.
  const tokenizer = monaco.languages.setMonarchTokensProvider('bau-dsl', {
    tokenizer: {
      root: [
        [/\b(?:test|expect)\b/, 'keyword'],
        [/[A-Za-z_][\w-]*(?=\s*=)/, 'parameter'],
        [/^\s*[A-Za-z_][\w-]*(?=\s|$)/, 'action'],
        [/"([^"\\]|\\.)*$/, 'string.invalid'],
        [/"/, { token: 'string.quote', next: '@string' }],
        [/-?\b\d+(?:\.\d+)?\b/, 'number'],
        [/\b(?:true|false|null)\b/, 'constant'],
        [/[=:]/, 'delimiter'],
      ],
      string: [
        [/\x24\{[A-Za-z_][\w-]*\}/, 'variable'],
        [/[^\\\"\x24]+/, 'string'],
        [/\\./, 'string.escape'],
        [/\x24/, 'string'],
        [/"/, { token: 'string.quote', next: '@pop' }],
      ],
    },
  });
  monaco.editor.defineTheme('bau-lab', {
    base: 'vs', inherit: true,
    rules: [
      { token: 'keyword', foreground: '6742a5', fontStyle: 'bold' },
      { token: 'action', foreground: '20579c', fontStyle: 'bold' },
      { token: 'parameter', foreground: '205d6a' },
      { token: 'string', foreground: '8a391f' },
      { token: 'variable', foreground: '985806', fontStyle: 'bold' },
      { token: 'number', foreground: '547128' },
    ],
    colors: { 'editor.background': '#fcfdff', 'editor.lineHighlightBackground': '#eef3fa' },
  });
  return [tokenizer];
}

