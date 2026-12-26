import { DatePipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialog, MatDialogModule } from '@angular/material/dialog';
import { filter, map, Observable } from 'rxjs';
import { Booking } from '../core/models';

@Component({
  selector: 'app-confirm-cancel',
  imports: [MatDialogModule, MatButton, DatePipe],
  template: `
    <h2 mat-dialog-title>{{ series ? 'Cancel this and later weeks?' : 'Cancel this booking?' }}</h2>
    <mat-dialog-content>
      <p>
        {{ booking.resource }}, {{ booking.startsAt | date: 'EEE d MMM, HH:mm' }} to
        {{ booking.endsAt | date: 'HH:mm' }}.
        {{
          series
            ? 'This week and every later week of the series become free for others.'
            : 'The slot becomes free for others.'
        }}
      </p>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button matButton mat-dialog-close type="button">
        {{ series ? 'Keep them' : 'Keep booking' }}
      </button>
      <button matButton="filled" [mat-dialog-close]="true" type="button">
        {{ series ? 'Cancel these weeks' : 'Cancel booking' }}
      </button>
    </mat-dialog-actions>
  `,
})
export class ConfirmCancel {
  private readonly data = inject<{ booking: Booking; series: boolean }>(MAT_DIALOG_DATA);
  protected readonly booking = this.data.booking;
  protected readonly series = this.data.series;
}

/** Emits once if the person confirms, and not at all if they back out. */
export function confirmCancel(
  dialog: MatDialog,
  booking: Booking,
  series = false,
): Observable<true> {
  return dialog
    .open(ConfirmCancel, { data: { booking, series }, maxWidth: '28rem' })
    .afterClosed()
    .pipe(
      filter((confirmed) => confirmed === true),
      map(() => true as const),
    );
}
