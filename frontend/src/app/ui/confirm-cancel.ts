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
    <h2 mat-dialog-title>Cancel this booking?</h2>
    <mat-dialog-content>
      <p>
        {{ booking.resource }}, {{ booking.startsAt | date: 'EEE d MMM, HH:mm' }} to
        {{ booking.endsAt | date: 'HH:mm' }}. The slot becomes free for others.
      </p>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button matButton mat-dialog-close type="button">Keep booking</button>
      <button matButton="filled" [mat-dialog-close]="true" type="button">Cancel booking</button>
    </mat-dialog-actions>
  `,
})
export class ConfirmCancel {
  protected readonly booking = inject<Booking>(MAT_DIALOG_DATA);
}

/** Emits once if the person confirms, and not at all if they back out. */
export function confirmCancel(dialog: MatDialog, booking: Booking): Observable<true> {
  return dialog
    .open(ConfirmCancel, { data: booking, maxWidth: '28rem' })
    .afterClosed()
    .pipe(
      filter((confirmed) => confirmed === true),
      map(() => true as const),
    );
}
