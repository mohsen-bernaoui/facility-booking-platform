import { DatePipe } from '@angular/common';
import { Component, computed, input } from '@angular/core';
import { Booking } from '../core/models';
import { place, Span } from '../core/time';

/**
 * One resource's day as a strip. It is a picture for comparing at a glance: the same facts are in
 * the row's status text and the panel's list, so it is hidden from screen readers.
 */
@Component({
  selector: 'app-day-line',
  imports: [DatePipe],
  host: { 'aria-hidden': 'true' },
  template: `
    <div class="line">
      @for (block of blocks(); track block.booking.id) {
        <span
          class="busy"
          [class.mine]="block.booking.mine"
          [style.left.%]="block.left"
          [style.width.%]="block.width"
          >{{ block.booking.mine ? 'You' : block.booking.organiser }}</span
        >
      }
      @if (chosen(); as slot) {
        <span class="chosen" [style.left.%]="slot.left" [style.width.%]="slot.width"></span>
      }
    </div>
    <div class="hours">
      @for (tick of ticks(); track tick.at) {
        <span [style.left.%]="tick.left">{{ tick.at | date: 'HH' }}</span>
      }
    </div>
  `,
  styles: `
    :host {
      display: block;
    }
    .line {
      position: relative;
      height: 28px;
      border-radius: 6px;
      overflow: hidden;
      background: var(--mat-sys-surface-container);
    }
    .line span {
      position: absolute;
      inset-block: 0;
      overflow: hidden;
      white-space: nowrap;
    }
    .busy {
      padding: 0 4px;
      font: var(--mat-sys-label-small);
      line-height: 28px;
      background: var(--mat-sys-tertiary-container);
      color: var(--mat-sys-on-tertiary-container);
      border-inline: 1px solid var(--mat-sys-surface);
    }
    .busy.mine {
      background: var(--mat-sys-primary);
      color: var(--mat-sys-on-primary);
    }
    .chosen {
      border: 2px dashed var(--mat-sys-primary);
      border-radius: 6px;
    }
    .hours {
      position: relative;
      height: 16px;
      font: var(--mat-sys-label-small);
      color: var(--mat-sys-on-surface-variant);
    }
    .hours span {
      position: absolute;
    }
  `,
})
export class DayLine {
  readonly bookings = input.required<Booking[]>();
  readonly range = input.required<Span>();
  readonly slot = input<Span | null>(null);

  protected readonly blocks = computed(() =>
    this.bookings().flatMap((booking) => {
      const at = place(
        { start: Date.parse(booking.startsAt), end: Date.parse(booking.endsAt) },
        this.range(),
      );
      return at ? [{ booking, ...at }] : [];
    }),
  );
  protected readonly chosen = computed(() => {
    const slot = this.slot();
    return slot ? place(slot, this.range()) : null;
  });
  protected readonly ticks = computed(() => {
    const { start, end } = this.range();
    const ticks = [];
    // Every three hours, leaving room at the right edge for the last label.
    for (let at = start; at < end - 3_600_000; at += 3 * 3_600_000) {
      ticks.push({ at, left: ((at - start) / (end - start)) * 100 });
    }
    return ticks;
  });
}
