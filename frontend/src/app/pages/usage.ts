import { httpResource } from '@angular/common/http';
import { Component, computed, signal } from '@angular/core';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatProgressBar } from '@angular/material/progress-bar';
import { lastValue } from '../core/last-value';
import { Usage } from '../core/models';
import { LoadError } from '../ui/load-error';

/** Which rooms and equipment get used, and which get booked and then left empty. */
@Component({
  selector: 'app-usage',
  imports: [MatButtonToggleModule, MatProgressBar, LoadError],
  template: `
    <h1 tabindex="-1">Usage</h1>
    <div class="bar">
      <mat-button-toggle-group
        aria-label="Period"
        [value]="days()"
        (change)="days.set($event.value)"
      >
        <mat-button-toggle [value]="7">7 days</mat-button-toggle>
        <mat-button-toggle [value]="30">30 days</mat-button-toggle>
        <mat-button-toggle [value]="90">90 days</mat-button-toggle>
      </mat-button-toggle-group>
    </div>
    @if (usage.isLoading()) {
      <mat-progress-bar mode="indeterminate" aria-label="Loading usage" />
    }
    @if (usage.error(); as error) {
      <app-load-error title="Could not load usage" [error]="error" (retry)="usage.reload()" />
    }
    @if (rows(); as list) {
      <dl class="totals">
        <div>
          <dt>Hours booked</dt>
          <dd>{{ totals().hours }}</dd>
        </div>
        <div>
          <dt>Bookings</dt>
          <dd>{{ totals().bookings }}</dd>
        </div>
        <div>
          <dt>No-shows</dt>
          <dd>{{ totals().noShows }}</dd>
        </div>
      </dl>
      <div class="table-scroll" tabindex="0" role="region" aria-label="Usage table">
        <table>
          <caption class="visually-hidden">
            Use of each resource in the last
            {{
              days()
            }}
            days
          </caption>
          <thead>
            <tr>
              <th scope="col">Resource</th>
              <th scope="col" class="wide">Hours booked</th>
              <th scope="col" class="number">Bookings</th>
              <th scope="col" class="number">No-shows</th>
              <th scope="col" class="number">Cancelled</th>
            </tr>
          </thead>
          <tbody>
            @for (row of list; track row.id) {
              <tr>
                <th scope="row">
                  {{ row.name }}
                  <span class="muted"
                    >{{ row.location }}{{ row.active ? '' : ', deactivated' }}</span
                  >
                </th>
                <td>
                  <span class="hours">{{ row.hours }} h</span>
                  <span class="track" aria-hidden="true">
                    <span [style.width.%]="(row.hours / longest()) * 100"></span>
                  </span>
                </td>
                <td class="number">{{ row.bookings }}</td>
                <td class="number">{{ row.noShows }}</td>
                <td class="number">{{ row.cancelled }}</td>
              </tr>
            } @empty {
              <tr>
                <td colspan="5">There is nothing to report yet.</td>
              </tr>
            }
          </tbody>
        </table>
      </div>
      <p class="muted">
        Counts bookings that started in the period. A no-show is a booking released because nobody
        checked in.
      </p>
    }
  `,
  styles: `
    .totals {
      display: flex;
      flex-wrap: wrap;
      gap: 12px;
      margin: 16px 0;
    }
    .totals div {
      flex: 1 1 160px;
      padding: 12px 16px;
      border: 1px solid var(--mat-sys-outline-variant);
      border-radius: 12px;
      background: var(--mat-sys-surface-container-lowest);
    }
    dt {
      color: var(--mat-sys-on-surface-variant);
    }
    dd {
      margin: 0;
      font: var(--mat-sys-headline-medium);
      font-variant-numeric: tabular-nums;
    }
    table {
      border-collapse: collapse;
      background: var(--mat-sys-surface-container-lowest);
    }
    th,
    td {
      padding: 10px 12px;
      border-bottom: 1px solid var(--mat-sys-outline-variant);
      text-align: left;
      vertical-align: middle;
    }
    tbody th {
      font-weight: 600;
    }
    tbody th span {
      display: block;
      font-weight: 400;
    }
    .wide {
      width: 40%;
    }
    .number {
      text-align: right;
      font-variant-numeric: tabular-nums;
    }
    .hours {
      display: block;
      font-variant-numeric: tabular-nums;
    }
    .track {
      display: block;
      height: 8px;
      margin-top: 4px;
      border-radius: 4px;
      background: var(--mat-sys-surface-container-high);
    }
    .track span {
      display: block;
      height: 100%;
      border-radius: 4px;
      background: var(--mat-sys-primary);
    }
  `,
})
export class UsagePage {
  protected readonly days = signal(30);
  protected readonly usage = httpResource<Usage[]>(() => ({
    url: '/api/admin/usage',
    params: { days: this.days() },
  }));
  protected readonly rows = lastValue(this.usage, () => `${this.days()}`);
  protected readonly longest = computed(() =>
    Math.max(1, ...(this.rows() ?? []).map((r) => r.hours)),
  );
  protected readonly totals = computed(() => {
    const rows = this.rows() ?? [];
    const sum = (pick: (row: Usage) => number) => rows.reduce((total, row) => total + pick(row), 0);
    return {
      hours: Math.round(sum((r) => r.hours) * 10) / 10,
      bookings: sum((r) => r.bookings),
      noShows: sum((r) => r.noShows),
    };
  });
}
