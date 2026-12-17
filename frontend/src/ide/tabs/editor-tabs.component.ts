import { Component, input, output } from '@angular/core';

@Component({
  selector: 'nav[bau-editor-tabs]',
  templateUrl: './editor-tabs.component.html',
  host: {
    class: 'tabs',
    'aria-label': 'Editor-Tabs',
  },
})
export class EditorTabsComponent {
  readonly tabs = input.required<readonly { id: number }[]>();
  readonly activeTabId = input.required<number | undefined>();
  readonly tabSelected = output<number>();
  readonly newTabRequested = output<void>();
}
