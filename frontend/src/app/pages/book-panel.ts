import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  linkedSignal,
  OnInit,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { FormControl, FormGroup, FormGroupDirective, ReactiveFormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { switchMap } from 'rxjs';
import { Api } from '../core/api';
import { errorMessage } from '../core/errors';
import { Booking, ScheduleRow } from '../core/models';
import { Span, timeInput } from '../core/time';
import { confirmCancel } from '../ui/confirm-cancel';

/** One resource's day and the form to book it. A different resource gets a new panel. */
@Component({
  selector: 'app-book-panel',
  imports: [
    ReactiveFormsModule,
    MatFormFieldModule,
    MatInput,
    MatSelectModule,
    MatButton,
    DatePipe,
  ],
  host: { role: 'region', 'aria-labelledby': 'panel-title' },
  templateUrl: './book-panel.html',
  styleUrl: './book-panel.scss',
})
export class BookPanel implements OnInit {
  protected readonly api = inject(Api);
  private readonly snack = inject(MatSnackBar);
  private readonly dialog = inject(MatDialog);
  private readonly formDirective = viewChild(FormGroupDirective);

  readonly row = input.required<ScheduleRow & { clash?: Booking }>();
  readonly date = input.required<string>();
  readonly slot = input.required<Span | null>();
  readonly slotProblem = input.required<string | null>();
  readonly stale = input.required<boolean>();
  /** Owned by the page, so what you typed is still there in the next panel. */
  readonly form = input.required<FormGroup<{ title: FormControl<string> }>>();
  readonly closed = output<void>();

  /** A request can outlive the panel; its answer then has to be said somewhere else. */
  private gone = false;
  /** A refusal is about one slot, so it clears when the time changes. */
  protected readonly problem = linkedSignal({
    source: () => `${this.slot()?.start} ${this.slot()?.end}`,
    computation: () => '',
  });
  protected readonly weekChoices = Array.from({ length: 12 }, (_, i) => i + 1);
  protected readonly weeks = signal(1);
  /** The weeks of a refused series that someone else already has. */
  protected readonly clashes = linkedSignal<unknown, string[]>({
    source: () => this.problem(),
    computation: () => [],
  });
  protected readonly sending = computed(() => this.api.booking().has(this.row().resource.id));

  /** Why the button cannot be used right now, in words. */
  protected readonly blocked = computed(() => {
    if (this.stale()) {
      return 'Checking that day…';
    }
    if (this.slotProblem()) {
      return this.slotProblem();
    }
    const { clash, resource } = this.row();
    if (!clash) {
      return null;
    }
    return clash.mine
      ? `You already have ${resource.name} during that time.`
      : `${resource.name} is already booked for part of that time. Change From or To.`;
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => (this.gone = true));
  }

  ngOnInit(): void {
    // An error shown in the last panel does not belong to this one.
    this.form().markAsUntouched();
  }

  /** Someone else has the slot, so the only thing to do is wait for it. */
  protected readonly canWait = computed(() => {
    const clash = this.row().clash;
    return !!clash && !clash.mine && !this.stale() && !this.slotProblem();
  });

  protected wait(): void {
    const slot = this.slot();
    const control = this.form().controls.title;
    control.markAsTouched();
    if (control.invalid || !this.canWait() || this.sending() || !slot) {
      return;
    }
    const { id, name } = this.row().resource;
    this.problem.set('');
    this.api
      .joinWaitlist({
        resourceId: id,
        title: control.value.trim(),
        startsAt: new Date(slot.start).toISOString(),
        endsAt: new Date(slot.end).toISOString(),
      })
      .subscribe({
        next: () => {
          this.snack.open(
            `You are on the waiting list for ${name}. It is booked for you if it frees up.`,
            'Dismiss',
            { duration: 8000 },
          );
          this.focusTitle();
        },
        error: (e) => this.refused('You were not added to the waiting list.', e),
      });
  }

  protected book(): void {
    const slot = this.slot();
    if (this.form().invalid || this.blocked() || this.sending() || !slot) {
      return;
    }
    const { id, name } = this.row().resource;
    const control = this.form().controls.title;
    const sent = control.value;
    const weeks = this.weeks();
    this.problem.set('');
    this.api
      .book({
        resourceId: id,
        title: sent.trim(),
        startsAt: new Date(slot.start).toISOString(),
        endsAt: new Date(slot.end).toISOString(),
        repeatWeeks: weeks,
        timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
      })
      .subscribe({
        next: () => {
          // Clear the purpose only if it is still the one that was booked.
          if (control.value === sent) {
            if (this.gone) {
              control.reset();
            } else {
              this.formDirective()?.resetForm();
            }
          }
          if (!this.gone) {
            this.weeks.set(1);
          }
          this.snack.open(
            `Booked ${name}, ${timeInput(new Date(slot.start))} to ${timeInput(new Date(slot.end))}` +
              (weeks > 1 ? `, ${weeks} weeks in a row.` : '.'),
            'Dismiss',
            { duration: 6000 },
          );
        },
        error: (e) => this.refused(`${name} was not booked.`, e),
      });
  }

  protected checkIn(booking: Booking): void {
    this.api.checkIn(booking.id).subscribe({
      next: () => {
        this.snack.open('Checked in.', 'Dismiss', { duration: 6000 });
        this.focusTitle();
      },
      error: (e) => this.refused('Not checked in.', e),
    });
  }

  protected cancel(booking: Booking): void {
    if (this.api.cancelling().has(booking.id)) {
      return;
    }
    confirmCancel(this.dialog, booking)
      .pipe(switchMap(() => this.api.cancel(booking.id)))
      .subscribe({
        next: () => {
          this.snack.open('Booking cancelled.', 'Dismiss', { duration: 6000 });
          this.focusTitle();
        },
        error: (e) => {
          this.refused(`The booking of ${booking.resource} was not cancelled.`, e);
          this.focusTitle();
        },
      });
  }

  private refused(what: string, error: unknown): void {
    if (this.gone) {
      this.snack.open(`${what} ${errorMessage(error)}`, 'Dismiss');
    } else {
      this.problem.set(errorMessage(error));
      const body = error instanceof HttpErrorResponse ? error.error : null;
      this.clashes.set((body as { clashes?: string[] } | null)?.clashes ?? []);
    }
  }

  /** The button that was used may be about to disappear. */
  private focusTitle(): void {
    if (!this.gone) {
      document.getElementById('panel-title')?.focus();
    }
  }
}
