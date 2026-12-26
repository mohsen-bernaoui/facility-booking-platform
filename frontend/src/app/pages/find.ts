import { DatePipe } from '@angular/common';
import {
  afterNextRender,
  Component,
  computed,
  effect,
  inject,
  Injector,
  signal,
  untracked,
} from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatProgressBar } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { filter, fromEvent, interval, map, merge, Subject } from 'rxjs';
import { Api, ScheduleQuery } from '../core/api';
import { Auth } from '../core/auth';
import { liveSearch } from '../core/live-search';
import { ResourceType } from '../core/models';
import {
  dateInput,
  dayWindow,
  defaultSlot,
  localInstant,
  overlaps,
  slotEnd,
  slotError,
  Span,
  timelineRange,
} from '../core/time';
import { DayLine } from '../ui/day-line';
import { CheckInBanner } from '../ui/check-in-banner';
import { LoadError } from '../ui/load-error';
import { BookPanel } from './book-panel';

/** What survives the trip to the sign-in page and back when a session ends. */
interface Draft {
  date: string;
  from: string;
  to: string;
  title: string;
  selectedId: number | null;
}

function restore(key: string): Draft {
  const saved = JSON.parse(sessionStorage.getItem(key) ?? 'null') as Draft | null;
  // A day that has passed is not worth coming back to.
  return saved && saved.date >= dateInput(new Date())
    ? saved
    : { ...defaultSlot(new Date()), title: '', selectedId: null };
}

@Component({
  selector: 'app-find',
  imports: [
    CheckInBanner,
    MatFormFieldModule,
    MatInput,
    MatSelectModule,
    MatButton,
    MatProgressBar,
    DatePipe,
    DayLine,
    LoadError,
    BookPanel,
  ],
  templateUrl: './find.html',
  styleUrl: './find.scss',
})
export class Find {
  protected readonly Math = Math;
  private readonly api = inject(Api);
  private readonly snack = inject(MatSnackBar);
  private readonly injector = inject(Injector);
  private readonly draftKey = `booking.find.${inject(Auth).name}`;
  private readonly saved = restore(this.draftKey);

  protected readonly date = signal(this.saved.date);
  protected readonly from = signal(this.saved.from);
  protected readonly to = signal(this.saved.to);
  protected readonly type = signal<ResourceType | ''>('');
  protected readonly people = signal(0);
  protected readonly text = signal('');
  protected readonly selectedId = signal<number | null>(this.saved.selectedId);
  /** One purpose, kept while you try one room after another. */
  protected readonly form = new FormGroup({
    title: new FormControl(this.saved.title, {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(/\S/), Validators.maxLength(120)],
    }),
  });
  private readonly title = toSignal(this.form.controls.title.valueChanges, {
    initialValue: this.saved.title,
  });

  private readonly retrying = new Subject<void>();
  private readonly now = toSignal(interval(30_000).pipe(map(() => new Date())), {
    initialValue: new Date(),
  });
  private readonly query = computed<ScheduleQuery>(() => ({
    date: this.date(),
    type: this.type(),
    minCapacity: this.people(),
    q: this.text().trim(),
  }));
  protected readonly search = toSignal(
    liveSearch(
      toObservable(this.query).pipe(filter((q) => dayWindow(q.date) !== null)),
      this.query(),
      (q) => this.api.schedule(q),
      merge(
        this.retrying,
        this.api.changed,
        fromEvent(document, 'visibilitychange').pipe(filter(() => !document.hidden)),
      ),
    ),
  );

  protected readonly noDate = computed(() => dayWindow(this.date()) === null);
  /** True while what is on screen answers a different question from the one the form asks. */
  protected readonly pending = computed(() => {
    const shown = this.search()?.result?.query;
    return !shown || JSON.stringify(shown) !== JSON.stringify(this.query());
  });
  private readonly failed = computed(() => this.search()?.error !== undefined);
  protected readonly busy = computed(
    () => !this.noDate() && !this.failed() && (this.pending() || !!this.search()?.loading),
  );
  /** A failed search must not leave the previous answer standing as if it were its result. */
  protected readonly outdated = computed(() => this.failed() && this.pending());
  /** Bookings from another day are never shown, so nothing is called free on the strength of them. */
  protected readonly stale = computed(() => this.search()?.result?.query.date !== this.date());

  private readonly start = computed(() => localInstant(this.date(), this.from()));
  private readonly end = computed(() => slotEnd(this.date(), this.to()));
  protected readonly slotProblem = computed(() => slotError(this.start(), this.end(), this.now()));
  protected readonly slot = computed<Span | null>(() =>
    this.slotProblem() ? null : { start: this.start()!.getTime(), end: this.end()!.getTime() },
  );

  protected readonly rows = computed(() => {
    const slot = this.slot();
    const stale = this.stale();
    return this.search()?.result?.data.map(({ resource, bookings }) => {
      const shown = stale ? [] : bookings;
      const clash = slot
        ? shown.find((b) =>
            overlaps(slot, { start: Date.parse(b.startsAt), end: Date.parse(b.endsAt) }),
          )
        : undefined;
      return { resource, bookings: shown, clash };
    });
  });
  private readonly selected = computed(() =>
    this.rows()?.find((row) => row.resource.id === this.selectedId()),
  );
  /** A list of one, so that each resource gets a panel of its own. */
  protected readonly open = computed(() => {
    const row = this.selected();
    return row && !this.outdated() ? [row] : [];
  });
  protected readonly range = computed(() => {
    const day = dayWindow(this.search()?.result?.query.date ?? this.date())!;
    const spans = (this.rows() ?? []).flatMap((row) =>
      row.bookings.map((b) => ({ start: Date.parse(b.startsAt), end: Date.parse(b.endsAt) })),
    );
    const slot = this.slot();
    return timelineRange(day, slot ? [...spans, slot] : spans);
  });
  /** Whether the answer on screen was narrowed, which decides what an empty one means. */
  protected readonly filtered = computed(() => {
    const q = this.search()?.result?.query;
    return !!(q && (q.type || q.minCapacity || q.q));
  });

  constructor() {
    effect(() =>
      sessionStorage.setItem(
        this.draftKey,
        JSON.stringify({
          date: this.date(),
          from: this.from(),
          to: this.to(),
          title: this.title(),
          selectedId: this.selectedId(),
        } satisfies Draft),
      ),
    );
    // The open resource can drop out of the list: filtered out, or deactivated by an administrator.
    effect(() => {
      if (this.selectedId() !== null && this.rows() && !this.pending() && !this.selected()) {
        untracked(() => this.closeMissing());
      }
    });
  }

  protected select(id: number): void {
    this.selectedId.set(id);
    this.focus('panel-title');
  }

  protected close(): void {
    const id = this.selectedId();
    this.selectedId.set(null);
    this.focus(`book-${id}`);
  }

  protected clearFilters(): void {
    this.type.set('');
    this.people.set(0);
    this.text.set('');
    this.focus('find-title');
  }

  protected retry(): void {
    this.retrying.next();
  }

  private closeMissing(): void {
    this.selectedId.set(null);
    this.snack.open(
      'The open resource is no longer in this list, so its panel closed.',
      'Dismiss',
      { duration: 8000 },
    );
    afterNextRender(
      () => {
        if (document.activeElement === document.body) {
          document.getElementById('find-title')?.focus();
        }
      },
      { injector: this.injector },
    );
  }

  private focus(id: string): void {
    afterNextRender(() => document.getElementById(id)?.focus(), { injector: this.injector });
  }
}
