import { Component, input, output } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { errorMessage } from '../core/errors';

@Component({
  selector: 'app-load-error',
  imports: [MatButton],
  template: `
    <div class="card problem" role="alert">
      <h2>{{ title() }}</h2>
      <p>{{ message(error()) }}</p>
      <button matButton="outlined" type="button" (click)="retry.emit()">Try again</button>
    </div>
  `,
})
export class LoadError {
  readonly title = input.required<string>();
  readonly error = input.required<unknown>();
  readonly retry = output<void>();
  protected readonly message = errorMessage;
}
