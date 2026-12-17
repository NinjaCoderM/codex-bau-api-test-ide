import { AfterViewInit, Component, DestroyRef, ElementRef, ViewChild, computed, inject, signal } from '@angular/core';
import type * as Monaco from 'monaco-editor';
import { DiagnosticsComponent } from './ide/diagnostics/diagnostics.component';
import { TestResultComponent } from './ide/results/test-result.component';
import { EditorTabsComponent } from './ide/tabs/editor-tabs.component';
import { api, projects, type Completion, type DslError, type Project, type RunResult } from './api';
import { language, loadMonaco, type MonacoRuntime } from './monaco';
import { example } from './example';

type Tab = { id: number; projectId: string; model: Monaco.editor.ITextModel; view?: Monaco.editor.ICodeEditorViewState | null };

@Component({
  selector: 'bau-app',
  imports: [EditorTabsComponent, DiagnosticsComponent, TestResultComponent],
  templateUrl: './editor.component.html',
})
export class EditorComponent implements AfterViewInit {
  @ViewChild('editorHost', { static: true }) private host!: ElementRef<HTMLDivElement>;
  private readonly destroy = inject(DestroyRef);
  private readonly disposables: Monaco.IDisposable[] = [];
  private monaco?: MonacoRuntime;
  private editor?: Monaco.editor.IStandaloneCodeEditor;
  private timer?: number;
  private analysis?: AbortController;
  private nextTab = 0;
  private contextRevision = 0;
  readonly tabs = signal<Tab[]>([]);
  readonly active = signal<Tab | undefined>(undefined);
  readonly available = signal<Project[]>([]);
  readonly errors = signal<DslError[]>([]);
  readonly result = signal<RunResult | undefined>(undefined);
  readonly message = signal('');
  readonly busy = signal(false);
  readonly checking = signal(false);
  readonly canRun = computed(() => !!this.active()?.projectId && !this.busy() && !this.checking() && !this.errors().length);

  constructor() {
    this.destroy.onDestroy(() => {
      this.analysis?.abort();
      window.clearTimeout(this.timer);
      this.disposables.forEach(item => item.dispose());
      this.editor?.dispose();
      this.tabs().forEach(tab => tab.model.dispose());
    });
  }

  async ngAfterViewInit(): Promise<void> {
    try {
      const [monaco, available] = await Promise.all([loadMonaco(), projects()]);
      this.available.set(available.projects);
      this.monaco = monaco;
      this.disposables.push(...language(monaco));
      //monaco-editor https://microsoft.github.io/monaco-editor/typedoc/functions/editor_editor_api.editor.create.html
      this.editor = monaco.editor.create(this.host.nativeElement, {
        model: null, theme: 'bau-lab', automaticLayout: true,
        minimap: { enabled: false }, tabSize: 4, insertSpaces: true, detectIndentation: false,
        fontSize: 14, wordWrap: 'on', fixedOverflowWidgets: true, scrollBeyondLastLine: false,
        quickSuggestions: { other: true, strings: true, comments: false },
      });
      this.disposables.push(this.editor.onDidChangeModelContent(() => this.scheduleAnalysis()));
      this.disposables.push(monaco.languages.registerDocumentFormattingEditProvider('bau-dsl', {
        provideDocumentFormattingEdits(model) {
          const before = model.getValue();
          const formatted = model.getLinesContent().map(line => line.replace(/^[ \t]+/, indent => {
            let columns = 0;
            for (const character of indent) columns += character === '\t' ? 4 - columns % 4 : 1;
            return ' '.repeat(columns);
          }).trimEnd()).join(model.getEOL());
          return before === formatted ? [] : [{ range: model.getFullModelRange(), text: formatted }];
        },
      }));
      // Liefert Vorschläge für die Autovervollständigung über /api/complete.
      this.disposables.push(monaco.languages.registerCompletionItemProvider('bau-dsl', {
        triggerCharacters: ['=', '"', ' ', '$', '{'],
        provideCompletionItems: async (model, position, _context, token) => {
          const tab = this.active();
          if (!tab || tab.model !== model) return { suggestions: [] };
          const version = model.getVersionId();
          const revision = this.contextRevision;
          const projectId = tab.projectId;
          const controller = new AbortController();
          const subscription = token.onCancellationRequested(() => controller.abort());
          const kinds = monaco.languages.CompletionItemKind;
          const mapping = { action: kinds.Function, parameter: kinds.Property, value: kinds.Value, variable: kinds.Variable, keyword: kinds.Keyword };
          try {
            const { items } = await api<{ items: Completion[] }>('complete', { projectId, text: model.getValue(), position }, controller.signal);
            if (token.isCancellationRequested || !this.current(tab, projectId, version, revision)) return { suggestions: [] };
            return { suggestions: items.map(item => ({ ...item, kind: mapping[item.kind] })) };
          } catch { return { suggestions: [] }; }
          finally { subscription.dispose(); }
        },
      }));
      this.addTab(example);
    } catch (error) { this.showError(error); }
  }

  addTab(text = ''): void {
    const monaco = this.monaco;
    if (!monaco) return;
    const id = ++this.nextTab;
    const model = monaco.editor.createModel(text, 'bau-dsl', monaco.Uri.parse('inmemory://tests/' + id + '.bau'));
    model.updateOptions({ tabSize: 4, insertSpaces: true });
    const tab = { id, model, projectId: this.active()?.projectId ?? this.available()[0]?.projectId ?? '' };
    this.tabs.update(tabs => [...tabs, tab]);
    this.selectTab(id);
  }

  selectTab(tabId: number): void {
    const tab = this.tabs().find(item => item.id === tabId);
    if (!tab) return;
    const current = this.active();
    this.contextRevision++;
    if (current) current.view = this.editor?.saveViewState();
    this.active.set(tab);
    this.editor?.setModel(tab.model);
    if (tab.view) this.editor?.restoreViewState(tab.view);
    this.scheduleAnalysis();
  }

  selectProject(value: string): void {
    const tab = this.active();
    if (!tab) return;
    this.contextRevision++;
    tab.projectId = value;
    this.scheduleAnalysis();
  }

  pointTo(range: DslError['range']): void {
    this.editor?.setSelection(range);
    this.editor?.revealLineInCenter(range.startLineNumber);
    this.editor?.focus();
  }

  private current(tab: Tab, projectId: string, version: number, revision: number): boolean {
    return this.contextRevision === revision && this.active() === tab &&
      tab.projectId === projectId && tab.model.getVersionId() === version;
  }

  private scheduleAnalysis(): void {
    window.clearTimeout(this.timer);
    this.analysis?.abort();
    const tab = this.active();
    if (!tab?.projectId) return;
    this.errors.set([]);
    this.result.set(undefined);
    this.checking.set(true);
    this.monaco?.editor.setModelMarkers(tab.model, 'bau', []);
    this.timer = window.setTimeout(() => void this.analyze(tab), 240);
  }

  private async analyze(tab: Tab): Promise<void> {
    const version = tab.model.getVersionId();
    const revision = this.contextRevision;
    const projectId = tab.projectId;
    const controller = new AbortController();
    this.analysis = controller;
    try {
      const reply = await api<{ dslErrors: DslError[] }>('analyze', { projectId, text: tab.model.getValue() }, controller.signal);
      if (this.current(tab, projectId, version, revision)) { this.message.set(''); this.showDiagnostics(tab, reply.dslErrors); }
    } catch (error) {
      if (!controller.signal.aborted && this.current(tab, projectId, version, revision)) this.showError(error);
    } finally {
      if (!controller.signal.aborted && this.current(tab, projectId, version, revision)) this.checking.set(false);
    }
  }

  async run(): Promise<void> {
    const tab = this.active();
    if (!tab || !this.canRun()) return;
    const version = tab.model.getVersionId();
    const revision = this.contextRevision;
    const projectId = tab.projectId;
    this.busy.set(true);
    this.message.set('');
    try {
      const result = await api<RunResult>('run', { projectId, text: tab.model.getValue() });
      if (this.current(tab, projectId, version, revision)) {
        this.result.set(result);
        this.showDiagnostics(tab, result.dslErrors);
      }
    } catch (error) {
      if (this.current(tab, projectId, version, revision)) this.showError(error);
    } finally { this.busy.set(false); }
  }

  private showDiagnostics(tab: Tab, errors: DslError[]): void {
    const monaco = this.monaco;
    if (monaco) monaco.editor.setModelMarkers(tab.model, 'bau',
      errors.map(error => ({ ...error.range, message: error.message, code: error.code, severity: monaco.MarkerSeverity.Error })));
    this.errors.set(errors);
  }

  private showError(error: unknown): void {
    this.message.set(error instanceof Error ? error.message : String(error));
  }
}
