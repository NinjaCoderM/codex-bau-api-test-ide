import { AfterViewInit, Component, inject, viewChild } from '@angular/core';
import { DiagnosticsComponent } from './diagnostics/diagnostics.component';
import { DslEditorComponent } from './editor/dsl-editor.component';
import { TestResultComponent } from './results/test-result.component';
import { EditorTabsComponent } from './tabs/editor-tabs.component';
import { Workspace } from './workspace/workspace';

@Component({
  selector: 'bau-app',
  imports: [EditorTabsComponent, DslEditorComponent, DiagnosticsComponent, TestResultComponent],
  providers: [Workspace],
  templateUrl: './ide-page.component.html',
})
export class IdePageComponent implements AfterViewInit {
  readonly workspace = inject(Workspace);
  private readonly editor = viewChild.required(DslEditorComponent);

  ngAfterViewInit(): void {
    void this.workspace.initialize(this.editor().initialize());
  }
}
