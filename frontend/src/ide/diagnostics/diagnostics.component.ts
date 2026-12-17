import { Component, input, output } from '@angular/core';
import type { DslError } from '../../api';

@Component({
  selector: 'ul[bau-diagnostics]',
  templateUrl: './diagnostics.component.html',
  host: {
    class: 'errors',
    'aria-label': 'DSL-Fehler',
  },
})
export class DiagnosticsComponent {
  readonly errors = input.required<readonly DslError[]>();
  readonly rangeSelected = output<DslError['range']>();
}
