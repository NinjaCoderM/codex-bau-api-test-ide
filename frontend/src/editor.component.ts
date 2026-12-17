import { AfterViewInit, Component, inject, viewChild } from '@angular/core';
import { DiagnosticsComponent } from './ide/diagnostics/diagnostics.component';
import { DslEditorComponent } from './ide/editor/dsl-editor.component';
import { TestResultComponent } from './ide/results/test-result.component';
import { EditorTabsComponent } from './ide/tabs/editor-tabs.component';
import { Workspace } from './ide/workspace/workspace';

@Component({
  selector: 'bau-app',
  imports: [EditorTabsComponent, DslEditorComponent, DiagnosticsComponent, TestResultComponent],
  providers: [Workspace],
  templateUrl: './editor.component.html',
})
export class EditorComponent implements AfterViewInit {
  readonly workspace = inject(Workspace);
  private readonly editor = viewChild.required(DslEditorComponent);

  ngAfterViewInit(): void {
    void this.workspace.initialize(this.editor().initialize());
  }
}
