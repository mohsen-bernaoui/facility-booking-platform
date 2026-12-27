import { HttpClient } from '@angular/common/http';
import { inject, Injectable, signal, WritableSignal } from '@angular/core';
import { defer, finalize, map, Observable, Subject } from 'rxjs';
import { AdminResource, Booking, Resource, ResourceType, ScheduleRow, WaitlistEntry } from './models';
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
  /** Weeks in a row, the first included. */
  repeatWeeks?: number;
  timeZone?: string;
}

export type ResourceDetails = Omit<Resource, 'id'>;

/** The calls that need more than a URL. Plain reads use `httpResource` where they are shown. */
@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);

  /** Emits after any attempt to book or cancel, so whatever is on screen can fetch again. */
  readonly changed = new Subject<void>();
  /** Ids of the resources being booked and the bookings being cancelled right now. */
  readonly booking = signal<ReadonlySet<number>>(new Set());
  readonly cancelling = signal<ReadonlySet<number>>(new Set());
  readonly checkingIn = signal<ReadonlySet<number>>(new Set());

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
    return this.tracked(
      this.booking,
      booking.resourceId,
      this.http.post<Booking>('/api/bookings', booking),
    );
  }

  cancel(id: number): Observable<Booking> {
    return this.tracked(
      this.cancelling,
      id,
      this.http.post<Booking>(`/api/bookings/${id}/cancel`, null),
    );
  }

  checkIn(id: number): Observable<Booking> {
    return this.tracked(
      this.checkingIn,
      id,
      this.http.post<Booking>(`/api/bookings/${id}/check-in`, null),
    );
  }

  /** Cancels this week and the later ones. */
  cancelSeries(id: number): Observable<Booking> {
    return this.tracked(
      this.cancelling,
      id,
      this.http.post<Booking>(`/api/bookings/${id}/cancel-series`, null),
    );
  }

  joinWaitlist(wanted: NewBooking): Observable<WaitlistEntry> {
    return this.tracked(
      this.booking,
      wanted.resourceId,
      this.http.post<WaitlistEntry>('/api/waitlist', wanted),
    );
  }

  leaveWaitlist(id: number): Observable<void> {
    return this.http.delete<void>(`/api/waitlist/${id}`);
  }

  /** Fetched rather than linked, because the request needs the sign-in token. */
  downloadCalendar(id: number): Observable<void> {
    return this.http.get(`/api/bookings/${id}/calendar.ics`, { responseType: 'blob' }).pipe(
      map((file) => {
        const link = document.createElement('a');
        link.href = URL.createObjectURL(file);
        link.download = `booking-${id}.ics`;
        link.click();
        URL.revokeObjectURL(link.href);
      }),
    );
  }

  private tracked<T>(
    busy: WritableSignal<ReadonlySet<number>>,
    id: number,
    request: Observable<T>,
  ): Observable<T> {
    return defer(() => {
      busy.update((ids) => new Set(ids).add(id));
      return request.pipe(
        finalize(() => {
          busy.update((ids) => new Set([...ids].filter((other) => other !== id)));
          this.changed.next();
        }),
      );
    });
  }

  saveResource(id: number | null, details: ResourceDetails): Observable<AdminResource> {
    return id === null
      ? this.http.post<AdminResource>('/api/admin/resources', details)
      : this.http.put<AdminResource>(`/api/admin/resources/${id}`, details);
  }
}
