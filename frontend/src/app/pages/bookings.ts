import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatDialog } from '@angular/material/dialog';
import { MatPaginator } from '@angular/material/paginator';
import { MatProgressBar } from '@angular/material/progress-bar';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTableModule } from '@angular/material/table';
import { switchMap } from 'rxjs';
import { Api } from '../core/api';
import { Auth } from '../core/auth';
import { errorMessage } from '../core/errors';
import { lastValue } from '../core/last-value';
import { Booking, Page } from '../core/models';
import { confirmCancel } from '../ui/confirm-cancel';
import { LoadError } from '../ui/load-error';

@Component({
  selector: 'app-bookings',
  imports: [
    MatTableModule,
    MatButtonToggleModule,
    MatPaginator,
    MatButton,
    MatProgressBar,
    DatePipe,
    LoadError,
  ],
  templateUrl: './bookings.html',
})
export class Bookings {
  private readonly api = inject(Api);
  private readonly dialog = inject(MatDialog);
  private readonly snack = inject(MatSnackBar);
  protected readonly auth = inject(Auth);

  protected readonly past = signal(false);
  protected readonly everyone = signal(false);
  protected readonly page = signal(0);

  protected readonly list = httpResource<Page<Booking>>(() => ({
    url: this.everyone() ? '/api/manage/bookings' : '/api/bookings/mine',
    params: { past: this.past(), page: this.page() },
  }));
  protected readonly data = lastValue(
    this.list,
    () => `${this.everyone()} ${this.past()} ${this.page()}`,
  );
  protected readonly columns = computed(() => [
    'when',
    'resource',
    'title',
    ...(this.everyone() ? ['organiser'] : []),
    ...(this.past() ? ['status'] : ['actions']),
  ]);

  protected show(past: boolean, everyone: boolean): void {
    this.past.set(past);
    this.everyone.set(everyone);
    this.page.set(0);
  }

  protected cancel(booking: Booking): void {
    confirmCancel(this.dialog, booking)
      .pipe(switchMap(() => this.api.cancel(booking.id)))
      .subscribe({
        next: () => {
          this.snack.open('Booking cancelled.', 'Dismiss', { duration: 6000 });
          // The last row of a later page has gone, so step back to one that has something.
          if (this.data()?.items.length === 1 && this.page() > 0) {
            this.page.update((p) => p - 1);
          } else {
            this.list.reload();
          }
          document.querySelector<HTMLElement>('main h1')?.focus();
        },
        error: (e) => {
          this.snack.open(errorMessage(e), 'Dismiss');
          this.list.reload();
        },
      });
  }
}
