import { DatePipe } from '@angular/common';
import { afterNextRender, Component, computed, inject, Injector, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatProgressBar } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { filter, interval, map, Subject } from 'rxjs';
import { Api, ScheduleQuery } from '../core/api';
import { liveSearch } from '../core/live-search';
import { ResourceType } from '../core/models';
import {
  dayWindow,
  defaultSlot,
  localInstant,
  overlaps,
  slotError,
  Span,
  timelineRange,
} from '../core/time';
import { DayLine } from '../ui/day-line';
import { LoadError } from '../ui/load-error';
import { BookPanel } from './book-panel';

@Component({
  selector: 'app-find',
  imports: [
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
  private readonly api = inject(Api);
  private readonly injector = inject(Injector);
  private readonly first = defaultSlot(new Date());

  protected readonly date = signal(this.first.date);
  protected readonly from = signal(this.first.from);
  protected readonly to = signal(this.first.to);
  protected readonly type = signal<ResourceType | ''>('');
  protected readonly people = signal(0);
  protected readonly text = signal('');
  protected readonly selectedId = signal<number | null>(null);
  protected readonly refresh = new Subject<void>();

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
      this.refresh,
    ),
  );

  protected readonly slotProblem = computed(() =>
    slotError(
      localInstant(this.date(), this.from()),
      localInstant(this.date(), this.to()),
      this.now(),
    ),
  );
  protected readonly slot = computed<Span | null>(() =>
    this.slotProblem()
      ? null
      : {
          start: localInstant(this.date(), this.from())!.getTime(),
          end: localInstant(this.date(), this.to())!.getTime(),
        },
  );
  /** True while what is on screen belongs to another day, so nothing may be called free. */
  protected readonly stale = computed(() => this.search()?.result?.query.date !== this.date());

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
  protected readonly selected = computed(() =>
    this.rows()?.find((row) => row.resource.id === this.selectedId()),
  );
  protected readonly range = computed(() => {
    const day = dayWindow(this.search()?.result?.query.date ?? this.date())!;
    const spans = (this.rows() ?? []).flatMap((row) =>
      row.bookings.map((b) => ({ start: Date.parse(b.startsAt), end: Date.parse(b.endsAt) })),
    );
    const slot = this.slot();
    return timelineRange(day, slot ? [...spans, slot] : spans);
  });
  protected readonly filtered = computed(() => !!(this.type() || this.people() || this.text()));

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
  }

  private focus(id: string): void {
    afterNextRender(() => document.getElementById(id)?.focus(), { injector: this.injector });
  }
}
