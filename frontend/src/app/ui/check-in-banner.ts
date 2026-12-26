import { DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Api } from '../core/api';
import { errorMessage } from '../core/errors';
import { Booking, Page } from '../core/models';

/** Your own bookings that are waiting for you to turn up, on the first screen you see. */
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
  private readonly mine = httpResource<Page<Booking>>(() => '/api/bookings/mine');
  protected readonly waiting = computed(() =>
    this.mine.hasValue() ? this.mine.value().items.filter((b) => b.canCheckIn) : [],
  );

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
