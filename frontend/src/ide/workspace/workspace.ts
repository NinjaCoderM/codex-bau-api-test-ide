import { computed, DestroyRef, inject, Injectable, signal } from '@angular/core';
import { api, projects, type Completion, type DslError, type Project, type RunResult, type SourcePosition } from '../../api';
import { example } from '../../example';

type Tab = Readonly<{ id: number; projectId: string; text: string }>;

@Injectable()
export class Workspace {
  private readonly destroy = inject(DestroyRef);
  private readonly tabList = signal<readonly Tab[]>([]);
  private readonly activeId = signal<number | undefined>(undefined);
  private nextTab = 0;
  private revision = 0;
  private timer?: number;
  private analysis?: AbortController;
  private execution?: AbortController;

  readonly tabs = this.tabList.asReadonly();
  readonly active = computed(() => this.tabs().find(tab => tab.id === this.activeId()));
  readonly available = signal<Project[]>([]);
  readonly errors = signal<DslError[]>([]);
  readonly result = signal<RunResult | undefined>(undefined);
  readonly message = signal('');
  readonly busy = signal(false);
  readonly checking = signal(false);
  readonly canRun = computed(() => !!this.active()?.projectId && !this.busy() && !this.checking() && !this.errors().length);

  constructor() {
    this.destroy.onDestroy(() => {
      window.clearTimeout(this.timer);
      this.analysis?.abort();
      this.execution?.abort();
    });
  }

  async initialize(editorReady: Promise<void>): Promise<void> {
    try {
      const [available] = await Promise.all([projects(), editorReady]);
      if (this.destroy.destroyed) return;
      this.available.set(available.projects);
      this.addTab(example);
    } catch (error) {
      if (!this.destroy.destroyed) this.showError(error);
    }
  }

  addTab(text = ''): void {
    const id = ++this.nextTab;
    const projectId = this.active()?.projectId ?? this.available()[0]?.projectId ?? '';
    this.tabList.update(tabs => [...tabs, { id, projectId, text }]);
    this.selectTab(id);
  }

  selectTab(id: number): void {
    if (!this.tabs().some(tab => tab.id === id)) return;
    this.activeId.set(id);
    this.scheduleAnalysis();
  }

  selectProject(projectId: string): void {
    const tab = this.active();
    if (!tab) return;
    this.updateTab({ ...tab, projectId });
  }

  changeText(id: number, text: string): void {
    const tab = this.tabs().find(item => item.id === id);
    if (tab && tab.text !== text) this.updateTab({ ...tab, text });
  }

  private updateTab(updated: Tab): void {
    this.tabList.update(tabs => tabs.map(tab => tab.id === updated.id ? updated : tab));
    if (updated.id === this.activeId()) this.scheduleAnalysis();
  }

  private isCurrent(revision: number): boolean {
    return !this.destroy.destroyed && this.revision === revision;
  }

  private scheduleAnalysis(): void {
    const revision = ++this.revision;
    window.clearTimeout(this.timer);
    this.analysis?.abort();
    const tab = this.active();
    this.errors.set([]);
    this.result.set(undefined);
    this.checking.set(!!tab?.projectId);
    if (!tab?.projectId) return;
    this.timer = window.setTimeout(() => void this.analyze(tab, revision), 240);
  }

  private async analyze({ projectId, text }: Tab, revision: number): Promise<void> {
    const controller = new AbortController();
    this.analysis = controller;
    try {
      const reply = await api<{ dslErrors: DslError[] }>('analyze', { projectId, text }, controller.signal);
      if (this.isCurrent(revision)) {
        this.message.set('');
        this.errors.set(reply.dslErrors);
      }
    } catch (error) {
      if (this.isCurrent(revision)) this.showError(error);
    } finally {
      if (this.isCurrent(revision)) {
        this.analysis = undefined;
        this.checking.set(false);
      }
    }
  }

  async run(): Promise<void> {
    const tab = this.active();
    if (!tab || !this.canRun()) return;
    const revision = this.revision;
    const controller = new AbortController();
    this.execution = controller;
    this.busy.set(true);
    this.message.set('');
    try {
      const { projectId, text } = tab;
      const result = await api<RunResult>('run', { projectId, text }, controller.signal);
      if (this.isCurrent(revision)) {
        this.result.set(result);
        this.errors.set(result.dslErrors);
      }
    } catch (error) {
      if (this.isCurrent(revision)) this.showError(error);
    } finally {
      this.execution = undefined;
      this.busy.set(false);
    }
  }

  readonly complete = async (
    tabId: number, text: string, position: SourcePosition, signal: AbortSignal,
  ): Promise<Completion[]> => {
    const tab = this.active();
    if (!tab?.projectId || tab.id !== tabId || tab.text !== text) return [];
    const revision = this.revision;
    try {
      const { items } = await api<{ items: Completion[] }>('complete', { projectId: tab.projectId, text, position }, signal);
      return this.isCurrent(revision) && !signal.aborted ? items : [];
    } catch {
      return [];
    }
  };

  private showError(error: unknown): void {
    this.message.set(error instanceof Error ? error.message : String(error));
  }
}
