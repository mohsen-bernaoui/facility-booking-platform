import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, linkedSignal, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatPaginator } from '@angular/material/paginator';
import { MatProgressBar } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { debounceTime } from 'rxjs';
import { lastValue } from '../core/last-value';
import { AUDIT_ACTIONS, AuditEntry, Page } from '../core/models';
import { dayWindow } from '../core/time';
import { LoadError } from '../ui/load-error';

@Component({
  selector: 'app-audit',
  imports: [
    MatFormFieldModule,
    MatInput,
    MatSelectModule,
    MatTableModule,
    MatPaginator,
    MatProgressBar,
    DatePipe,
    LoadError,
  ],
  templateUrl: './audit.html',
})
export class AuditLog {
  protected readonly actions = Object.entries(AUDIT_ACTIONS);
  protected readonly columns = ['when', 'who', 'action', 'what'];

  protected readonly actor = signal('');
  protected readonly action = signal('');
  protected readonly from = signal('');
  protected readonly to = signal('');
  private readonly typedActor = toSignal(toObservable(this.actor).pipe(debounceTime(300)), {
    initialValue: '',
  });

  private readonly filters = computed(() => {
    const actor = this.typedActor().trim();
    const from = dayWindow(this.from())?.from.toISOString();
    const to = dayWindow(this.to())?.to.toISOString();
    return {
      ...(actor && { actor }),
      ...(this.action() && { action: this.action() }),
      ...(from && { from }),
      ...(to && { to }),
    };
  });
  private readonly key = computed(() => JSON.stringify(this.filters()));
  /** Changing a filter returns to the first page. */
  protected readonly page = linkedSignal({ source: this.key, computation: () => 0 });

  protected readonly list = httpResource<Page<AuditEntry>>(() => ({
    url: '/api/admin/audit',
    params: { ...this.filters(), page: this.page() },
  }));
  protected readonly data = lastValue(this.list, () => `${this.key()} ${this.page()}`);
  /** Outlasts a change of page, so the pager keeps focus while the next page loads. */
  protected readonly pager = lastValue(this.list, this.key);
  protected readonly reversed = computed(
    () => !!this.from() && !!this.to() && this.from() > this.to(),
  );
  protected readonly count = computed(() => {
    const total = this.data()?.total;
    return total === undefined ? '' : `${total} ${total === 1 ? 'entry' : 'entries'} found`;
  });

  protected label(entry: AuditEntry): string {
    return AUDIT_ACTIONS[entry.action];
  }
}
