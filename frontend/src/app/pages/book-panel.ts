import { DatePipe } from '@angular/common';
import {
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';
import {
  FormControl,
  FormGroup,
  FormGroupDirective,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatSnackBar } from '@angular/material/snack-bar';
import { switchMap } from 'rxjs';
import { Api } from '../core/api';
import { errorMessage } from '../core/errors';
import { Booking, ScheduleRow } from '../core/models';
import { Span, timeInput } from '../core/time';
import { confirmCancel } from '../ui/confirm-cancel';

@Component({
  selector: 'app-book-panel',
  imports: [ReactiveFormsModule, MatFormFieldModule, MatInput, MatButton, DatePipe],
  host: { role: 'region', 'aria-labelledby': 'panel-title' },
  templateUrl: './book-panel.html',
  styleUrl: './book-panel.scss',
})
export class BookPanel {
  private readonly api = inject(Api);
  private readonly snack = inject(MatSnackBar);
  private readonly dialog = inject(MatDialog);
  private readonly formDirective = viewChild(FormGroupDirective);

  readonly row = input.required<ScheduleRow & { clash?: Booking }>();
  readonly date = input.required<string>();
  readonly slot = input.required<Span | null>();
  readonly slotProblem = input.required<string | null>();
  readonly stale = input.required<boolean>();
  readonly changed = output<void>();
  readonly closed = output<void>();

  protected readonly form = new FormGroup({
    title: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(/\S/), Validators.maxLength(120)],
    }),
  });
  private readonly resourceId = computed(() => this.row().resource.id);
  /** A refusal belongs to the resource it was about, so it clears when another is opened. */
  protected readonly problem = linkedSignal({ source: this.resourceId, computation: () => '' });
  protected readonly sending = signal(false);

  /** Why the button cannot be used right now, in words. */
  protected readonly blocked = computed(() => {
    if (this.stale()) {
      return 'Checking that day…';
    }
    if (this.slotProblem()) {
      return this.slotProblem();
    }
    return this.row().clash
      ? `${this.row().resource.name} is already booked for part of that time. Change From or To.`
      : null;
  });

  protected book(): void {
    const slot = this.slot();
    if (this.form.invalid || this.blocked() || this.sending() || !slot) {
      return;
    }
    const { id, name } = this.row().resource;
    this.sending.set(true);
    this.problem.set('');
    this.api
      .book({
        resourceId: id,
        title: this.form.getRawValue().title.trim(),
        startsAt: new Date(slot.start).toISOString(),
        endsAt: new Date(slot.end).toISOString(),
      })
      .subscribe({
        next: () => {
          this.sending.set(false);
          this.formDirective()?.resetForm();
          this.snack.open(
            `Booked ${name}, ${timeInput(new Date(slot.start))} to ${timeInput(new Date(slot.end))}.`,
            'Dismiss',
            { duration: 6000 },
          );
          this.changed.emit();
        },
        error: (e) => {
          this.sending.set(false);
          if (this.resourceId() === id) {
            this.problem.set(errorMessage(e));
          }
          this.changed.emit();
        },
      });
  }

  protected cancel(booking: Booking): void {
    confirmCancel(this.dialog, booking)
      .pipe(switchMap(() => this.api.cancel(booking.id)))
      .subscribe({
        next: () => {
          this.snack.open('Booking cancelled.', 'Dismiss', { duration: 6000 });
          this.changed.emit();
          document.getElementById('panel-title')?.focus();
        },
        error: (e) => {
          this.problem.set(errorMessage(e));
          this.changed.emit();
        },
      });
  }
}
