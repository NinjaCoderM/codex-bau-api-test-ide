import { Component, input } from '@angular/core';
import { JsonPipe } from '@angular/common';
import type { ActionResult } from '../../api';

@Component({
  selector: 'bau-action-result',
  imports: [JsonPipe],
  template: `
    <details class="action" [open]="value().status !== 'SKIPPED'">
      <summary><strong>{{ value().action }}</strong><span class="status" [attr.data-status]="value().status">{{ value().status }}</span></summary>
      @if (value().message; as message) { <p class="failure">{{ message }}</p> }
      @for (step of value().steps; track step.id) {
        <details class="step">
          <summary>
            <span>{{ step.operationId }} <small>{{ step.service }}</small></span>
            <span class="http">{{ step.response?.status ?? '—' }}</span>
            <span class="status" [attr.data-status]="step.status">{{ step.status }}</span>
          </summary>
          <div class="step-body">
            @if (step.message) { <p class="failure">{{ step.message }}</p> }
            @if (step.request; as request) {
              <p><strong>{{ request.method }}</strong> {{ request.url }}</p>
              @if (request.role) { <p>Rolle {{ request.role }}</p> }
              @if (request.body !== undefined) { <pre>{{ request.body | json }}</pre> }
            }
            @if (step.response; as response) {
              <p>HTTP {{ response.status }} · {{ step.durationMs }} ms</p>
              @if (response.body !== undefined) { <pre>{{ response.body | json }}</pre> }
            }
          </div>
        </details>
      }
      @for (child of value().children; track $index) { <bau-action-result [value]="child" /> }
    </details>
  `,
})
export class ActionResultComponent {
  readonly value = input.required<ActionResult>();
}
