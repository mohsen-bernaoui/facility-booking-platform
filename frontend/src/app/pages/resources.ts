import { httpResource } from '@angular/common/http';
import { Component } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { MatProgressBar } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { lastValue } from '../core/last-value';
import { AdminResource } from '../core/models';
import { LoadError } from '../ui/load-error';

@Component({
  selector: 'app-resources',
  imports: [MatTableModule, MatButton, MatProgressBar, RouterLink, LoadError],
  template: `
    <h1 tabindex="-1">Resources</h1>
    <div class="bar"><a matButton="filled" routerLink="new">Add resource</a></div>

    @if (list.isLoading() && !data()) {
      <mat-progress-bar mode="indeterminate" aria-label="Loading resources" />
    }
    @if (list.error(); as error) {
      <app-load-error title="Could not load resources" [error]="error" (retry)="list.reload()" />
    }
    @if (data(); as items) {
      @if (items.length) {
        <div class="table-scroll" tabindex="0" role="region" aria-label="Resources table">
          <table mat-table [dataSource]="items">
            <ng-container matColumnDef="name">
              <th mat-header-cell *matHeaderCellDef>Name</th>
              <td mat-cell *matCellDef="let r">
                <a [routerLink]="[r.resource.id]">{{ r.resource.name }}</a>
              </td>
            </ng-container>
            <ng-container matColumnDef="type">
              <th mat-header-cell *matHeaderCellDef>Type</th>
              <td mat-cell *matCellDef="let r">
                {{ r.resource.type === 'ROOM' ? 'Room' : 'Equipment' }}
              </td>
            </ng-container>
            <ng-container matColumnDef="location">
              <th mat-header-cell *matHeaderCellDef>Location</th>
              <td mat-cell *matCellDef="let r">{{ r.resource.location }}</td>
            </ng-container>
            <ng-container matColumnDef="capacity">
              <th mat-header-cell *matHeaderCellDef>People</th>
              <td mat-cell *matCellDef="let r">{{ r.resource.capacity }}</td>
            </ng-container>
            <ng-container matColumnDef="status">
              <th mat-header-cell *matHeaderCellDef>Status</th>
              <td mat-cell *matCellDef="let r">
                {{ r.resource.active ? 'Bookable' : 'Deactivated' }}
              </td>
            </ng-container>
            <ng-container matColumnDef="upcoming">
              <th mat-header-cell *matHeaderCellDef>Upcoming bookings</th>
              <td mat-cell *matCellDef="let r">{{ r.upcomingBookings }}</td>
            </ng-container>
            <tr mat-header-row *matHeaderRowDef="columns"></tr>
            <tr mat-row *matRowDef="let row; columns: columns"></tr>
          </table>
        </div>
      } @else {
        <div class="card"><p>No resources yet. Add the first room or item.</p></div>
      }
    }
  `,
})
export class Resources {
  protected readonly list = httpResource<AdminResource[]>(() => '/api/admin/resources');
  protected readonly data = lastValue(this.list, () => 0);
  protected readonly columns = ['name', 'type', 'location', 'capacity', 'status', 'upcoming'];
}
