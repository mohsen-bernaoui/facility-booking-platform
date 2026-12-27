import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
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
import { Booking, Page, WaitlistEntry } from '../core/models';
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
  protected readonly api = inject(Api);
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
  protected readonly waiting = httpResource<WaitlistEntry[]>(() => '/api/waitlist/mine');
  private readonly view = computed(() => `${this.everyone()} ${this.past()}`);
  protected readonly data = lastValue(this.list, () => `${this.view()} ${this.page()}`);
  /** Outlasts a change of page, so the pager keeps focus while the next page loads. */
  protected readonly pager = lastValue(this.list, this.view);
  protected readonly columns = computed(() => [
    'when',
    'resource',
    'title',
    ...(this.everyone() ? ['organiser'] : []),
    ...(this.past() ? ['status'] : ['actions']),
  ]);

  constructor() {
    // The last bookings of a later page can go while it is open; step back to one that has some.
    effect(() => {
      const shown = this.data();
      if (shown && !shown.items.length && this.page() > 0) {
        untracked(() => this.page.update((p) => p - 1));
      }
    });
  }

  protected show(past: boolean, everyone: boolean): void {
    this.past.set(past);
    this.everyone.set(everyone);
    this.page.set(0);
  }

  protected checkIn(booking: Booking): void {
    this.api.checkIn(booking.id).subscribe({
      next: () => {
        this.snack.open('Checked in.', 'Dismiss', { duration: 6000 });
        this.refresh();
      },
      error: (e) => {
        this.snack.open(errorMessage(e), 'Dismiss');
        this.refresh();
      },
    });
  }

  protected leave(entry: WaitlistEntry): void {
    this.api.leaveWaitlist(entry.id).subscribe({
      next: () => {
        this.snack.open('You left the waiting list.', 'Dismiss', { duration: 6000 });
        this.refresh();
      },
      error: (e) => {
        this.snack.open(errorMessage(e), 'Dismiss');
        this.refresh();
      },
    });
  }

  protected calendar(booking: Booking): void {
    this.api.downloadCalendar(booking.id).subscribe({
      error: () => this.snack.open('The calendar file did not download. Try again.', 'Dismiss'),
    });
  }

  protected cancel(booking: Booking, series = false): void {
    if (this.api.cancelling().has(booking.id)) {
      return;
    }
    confirmCancel(this.dialog, booking, series)
      .pipe(
        switchMap(() => (series ? this.api.cancelSeries(booking.id) : this.api.cancel(booking.id))),
      )
      .subscribe({
        next: () => {
          this.snack.open(series ? 'Bookings cancelled.' : 'Booking cancelled.', 'Dismiss', {
            duration: 6000,
          });
          this.refresh();
        },
        error: (e) => {
          this.snack.open(errorMessage(e), 'Dismiss');
          this.refresh();
        },
      });
  }

  private refresh(): void {
    this.list.reload();
    // Cancelling can move someone, possibly you, off the waiting list.
    this.waiting.reload();
    // The row that was acted on may be about to disappear.
    document.querySelector<HTMLElement>('main h1')?.focus();
  }
}
