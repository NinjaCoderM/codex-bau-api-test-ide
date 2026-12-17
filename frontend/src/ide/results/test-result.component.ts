import { Component, input } from '@angular/core';
import type { RunResult } from '../../api';
import { ActionResultComponent } from './action-result.component';

@Component({
  selector: 'section[bau-test-result]',
  imports: [ActionResultComponent],
  templateUrl: './test-result.component.html',
  host: {
    class: 'panel',
    'aria-label': 'Testergebnis',
    'aria-live': 'polite',
  },
})
export class TestResultComponent {
  readonly result = input.required<RunResult | undefined>();
}
