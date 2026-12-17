import { Component, DestroyRef, effect, ElementRef, inject, input, output, signal } from '@angular/core';
import type * as Monaco from 'monaco-editor';
import type { Completion, DslError, SourcePosition, SourceRange } from '../../api';
import { DSL_LANGUAGE, loadMonaco, registerLanguage, type MonacoRuntime } from './monaco';

type Document = { id: number; text: string };
type EditorModel = {
  id: number;
  model: Monaco.editor.ITextModel;
  view?: Monaco.editor.ICodeEditorViewState | null;
};
type Runtime = { monaco: MonacoRuntime; editor: Monaco.editor.IStandaloneCodeEditor };
type Complete = (tabId: number, text: string, position: SourcePosition, signal: AbortSignal) => Promise<Completion[]>;

let nextEditorId = 0;

@Component({
  selector: 'div[bau-dsl-editor]',
  template: '',
  host: { class: 'editor' },
})
export class DslEditorComponent {
  readonly document = input.required<Document | undefined>();
  readonly diagnostics = input.required<readonly DslError[]>();
  readonly complete = input.required<Complete>();
  readonly textChanged = output<{ tabId: number; text: string }>();

  private readonly host = inject<ElementRef<HTMLDivElement>>(ElementRef);
  private readonly destroy = inject(DestroyRef);
  private readonly editorId = ++nextEditorId;
  private readonly runtime = signal<Runtime | undefined>(undefined);
  private readonly models = new Map<number, EditorModel>();
  private readonly disposables: Monaco.IDisposable[] = [];
  private activeModel?: EditorModel;

  constructor() {
    effect(() => {
      const runtime = this.runtime();
      const document = this.document();
      if (!runtime || !document) return;
      const model = this.showDocument(runtime, document);
      runtime.monaco.editor.setModelMarkers(model, 'bau', this.diagnostics().map(error => ({
        ...error.range,
        message: error.message,
        code: error.code,
        severity: runtime.monaco.MarkerSeverity.Error,
      })));
    });

    this.destroy.onDestroy(() => {
      this.disposables.forEach(item => item.dispose());
      this.runtime()?.editor.dispose();
      this.models.forEach(({ model }) => model.dispose());
      this.models.clear();
    });
  }

  async initialize(): Promise<void> {
    const monaco = await loadMonaco();
    if (this.destroy.destroyed) return;
    registerLanguage(monaco);
    //monaco-editor https://microsoft.github.io/monaco-editor/typedoc/functions/editor_editor_api.editor.create.html
    const editor = monaco.editor.create(this.host.nativeElement, {
      model: null, theme: 'bau-lab', automaticLayout: true,
      minimap: { enabled: false }, tabSize: 4, insertSpaces: true, detectIndentation: false,
      fontSize: 14, wordWrap: 'on', fixedOverflowWidgets: true, scrollBeyondLastLine: false,
      quickSuggestions: { other: true, strings: true, comments: false },
    });
    this.runtime.set({ monaco, editor });
    this.disposables.push(editor.onDidChangeModelContent(() => {
      const active = this.activeModel;
      if (active) this.textChanged.emit({ tabId: active.id, text: active.model.getValue() });
    }));

    const kinds = monaco.languages.CompletionItemKind;
    const mapping = { action: kinds.Function, parameter: kinds.Property, value: kinds.Value, variable: kinds.Variable, keyword: kinds.Keyword };
    // Liefert Vorschläge für die Autovervollständigung über /api/complete.
    this.disposables.push(monaco.languages.registerCompletionItemProvider(DSL_LANGUAGE, {
      triggerCharacters: ['=', '"', ' ', '$', '{'],
      provideCompletionItems: async (model, position, _context, token) => {
        const active = this.activeModel;
        if (active?.model !== model || token.isCancellationRequested) return { suggestions: [] };
        const version = model.getVersionId();
        const controller = new AbortController();
        const subscription = token.onCancellationRequested(() => controller.abort());
        try {
          const items = await this.complete()(active.id, model.getValue(), position, controller.signal);
          if (token.isCancellationRequested || editor.getModel() !== model || model.getVersionId() !== version) {
            return { suggestions: [] };
          }
          return { suggestions: items.map(item => ({ ...item, kind: mapping[item.kind] })) };
        } finally {
          subscription.dispose();
        }
      },
    }));
  }

  pointTo(range: SourceRange): void {
    const editor = this.runtime()?.editor;
    editor?.setSelection(range);
    editor?.revealLineInCenter(range.startLineNumber);
    editor?.focus();
  }

  private showDocument({ monaco, editor }: Runtime, document: Document): Monaco.editor.ITextModel {
    const previous = this.activeModel;
    if (previous?.id === document.id) return previous.model;
    if (previous) previous.view = editor.saveViewState();

    let active = this.models.get(document.id);
    if (!active) {
      const uri = monaco.Uri.from({ scheme: 'inmemory', path: `/tests/${this.editorId}/${document.id}.bau` });
      const model = monaco.editor.createModel(document.text, DSL_LANGUAGE, uri);
      model.updateOptions({ tabSize: 4, insertSpaces: true });
      active = { id: document.id, model };
      this.models.set(document.id, active);
    }

    this.activeModel = active;
    editor.setModel(active.model);
    if (active.view) editor.restoreViewState(active.view);
    return active.model;
  }
}
