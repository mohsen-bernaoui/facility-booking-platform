export type ResourceType = 'ROOM' | 'EQUIPMENT';

export interface Resource {
  id: number;
  version: number;
  name: string;
  type: ResourceType;
  location: string;
  capacity: number;
  description: string;
  active: boolean;
}

export interface Booking {
  id: number;
  resourceId: number;
  resource: string;
  /** Null when the reader may only know that the slot is taken. */
  title: string | null;
  organiser: string;
  mine: boolean;
  startsAt: string;
  endsAt: string;
  status: 'CONFIRMED' | 'CANCELLED' | 'RELEASED';
  canCancel: boolean;
  checkedIn: boolean;
  /** Open from 10 minutes before the start until 15 minutes after. */
  canCheckIn: boolean;
  /** Set when the booking is one week of a repeating series. */
  seriesId: string | null;
  /** Worth asking the organiser ahead of time whether they are still coming. */
  remind: boolean;
}

/** A place in the queue for a slot someone else has. */
export interface WaitlistEntry {
  id: number;
  resourceId: number;
  resource: string;
  title: string;
  startsAt: string;
  endsAt: string;
}

export interface ScheduleRow {
  resource: Resource;
  bookings: Booking[];
}

export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
}

export interface AdminResource {
  resource: Resource;
  upcomingBookings: number;
}

export const AUDIT_ACTIONS = {
  BOOKING_CREATED: 'Booked',
  BOOKING_CANCELLED: 'Booking cancelled',
  BOOKING_CHECKED_IN: 'Checked in',
  BOOKING_RELEASED: 'Released, no check-in',
  BOOKING_FROM_WAITLIST: 'Booked from waiting list',
  WAITLIST_JOINED: 'Joined waiting list',
  WAITLIST_LEFT: 'Left waiting list',
  RESOURCE_CREATED: 'Resource added',
  RESOURCE_UPDATED: 'Resource changed',
  RESOURCE_DEACTIVATED: 'Resource deactivated',
  RESOURCE_REACTIVATED: 'Resource reactivated',
} as const;

export interface Usage {
  id: number;
  name: string;
  type: ResourceType;
  location: string;
  active: boolean;
  bookings: number;
  hours: number;
  noShows: number;
  cancelled: number;
}

export interface AuditEntry {
  id: number;
  actor: string;
  /** The account's sign-in name. Unlike the display name, its owner cannot change it. */
  username: string;
  action: keyof typeof AUDIT_ACTIONS;
  target: string;
  occurredAt: string;
}
