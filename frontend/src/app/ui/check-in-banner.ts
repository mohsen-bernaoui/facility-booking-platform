import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { switchMap } from 'rxjs';
import { Api } from '../core/api';
import { errorMessage } from '../core/errors';
import { Booking, Page } from '../core/models';
import { confirmCancel } from './confirm-cancel';

/**
 * Your own bookings that are waiting for you to turn up, on the first screen you see. It also asks about the next
 * one that people tend to forget, early enough for someone else to take the slot.
 */
@Component({
  selector: 'app-check-in-banner',
  imports: [DatePipe, MatButton],
  template: `
    @for (booking of waiting(); track booking.id) {
      <section class="banner" [attr.aria-label]="'Check in to ' + booking.resource">
        <p>
          <strong>{{ booking.title }}</strong> in {{ booking.resource }},
          {{ booking.startsAt | date: 'HH:mm' }} to {{ booking.endsAt | date: 'HH:mm' }}.
          <span class="muted">Check in, or the room is released 15 minutes after the start.</span>
        </p>
        <button
          matButton="filled"
          type="button"
          [disabled]="api.checkingIn().has(booking.id)"
          disabledInteractive
          (click)="checkIn(booking)"
        >
          {{ api.checkingIn().has(booking.id) ? 'Checking in…' : 'Check in' }}
        </button>
      </section>
    }
    @if (reminder(); as booking) {
      <section class="banner ask" [attr.aria-label]="'Still coming to ' + booking.resource + '?'">
        <p>
          <strong>Still coming?</strong> {{ booking.title }} in {{ booking.resource }},
          {{ booking.startsAt | date: 'EEE d MMM, HH:mm' }}.
          <span class="muted">If your plans changed, cancel it so someone else can use it.</span>
        </p>
        <button
          matButton="outlined"
          type="button"
          [disabled]="api.cancelling().has(booking.id)"
          disabledInteractive
          (click)="cancel(booking)"
        >
          {{ api.cancelling().has(booking.id) ? 'Cancelling…' : 'Cancel booking' }}
        </button>
      </section>
    }
  `,
  styles: `
    .banner {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 8px 16px;
      margin-bottom: 16px;
      padding: 12px 16px;
      border-radius: 12px;
      background: var(--mat-sys-tertiary-container);
      color: var(--mat-sys-on-tertiary-container);
    }
    .ask {
      background: var(--mat-sys-surface-container-high);
      color: var(--mat-sys-on-surface);
    }
    p {
      margin: 0;
    }
    .muted {
      display: block;
      color: inherit;
    }
  `,
})
export class CheckInBanner {
  protected readonly api = inject(Api);
  private readonly snack = inject(MatSnackBar);
  private readonly dialog = inject(MatDialog);
  private readonly mine = httpResource<Page<Booking>>(() => '/api/bookings/mine');
  protected readonly waiting = computed(() =>
    this.mine.hasValue() ? this.mine.value().items.filter((b) => b.canCheckIn) : [],
  );
  /** One question at a time: the list is in order of start, so this is the next one. */
  protected readonly reminder = computed(() =>
    this.mine.hasValue() ? this.mine.value().items.find((b) => b.remind) : undefined,
  );

  protected cancel(booking: Booking): void {
    confirmCancel(this.dialog, booking)
      .pipe(switchMap(() => this.api.cancel(booking.id)))
      .subscribe({
        next: () => this.snack.open('Booking cancelled.', 'Dismiss', { duration: 6000 }),
        error: (e) => this.snack.open(errorMessage(e), 'Dismiss'),
      });
  }

  constructor() {
    this.api.changed.pipe(takeUntilDestroyed()).subscribe(() => this.mine.reload());
  }

  protected checkIn(booking: Booking): void {
    this.api.checkIn(booking.id).subscribe({
      next: () =>
        this.snack.open(`Checked in to ${booking.resource}.`, 'Dismiss', { duration: 6000 }),
      error: (e) => this.snack.open(errorMessage(e), 'Dismiss'),
    });
  }
}
