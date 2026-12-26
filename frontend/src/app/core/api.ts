import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { AdminResource, Booking, Resource, ResourceType, ScheduleRow } from './models';
import { dayWindow } from './time';

export interface ScheduleQuery {
  date: string;
  type: ResourceType | '';
  minCapacity: number;
  q: string;
}

export interface NewBooking {
  resourceId: number;
  title: string;
  startsAt: string;
  endsAt: string;
}

export type ResourceDetails = Omit<Resource, 'id'>;

/** The calls that need more than a URL. Plain reads use `httpResource` where they are shown. */
@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);

  schedule({ date, type, minCapacity, q }: ScheduleQuery): Observable<ScheduleRow[]> {
    const day = dayWindow(date)!;
    return this.http.get<ScheduleRow[]>('/api/schedule', {
      params: {
        from: day.from.toISOString(),
        to: day.to.toISOString(),
        minCapacity,
        q,
        ...(type && { type }),
      },
    });
  }

  book(booking: NewBooking): Observable<Booking> {
    return this.http.post<Booking>('/api/bookings', booking);
  }

  cancel(id: number): Observable<Booking> {
    return this.http.post<Booking>(`/api/bookings/${id}/cancel`, null);
  }

  saveResource(id: number | null, details: ResourceDetails): Observable<AdminResource> {
    return id === null
      ? this.http.post<AdminResource>('/api/admin/resources', details)
      : this.http.put<AdminResource>(`/api/admin/resources/${id}`, details);
  }
}
