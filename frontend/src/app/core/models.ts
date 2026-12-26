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
  status: 'CONFIRMED' | 'CANCELLED';
  canCancel: boolean;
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
  RESOURCE_CREATED: 'Resource added',
  RESOURCE_UPDATED: 'Resource changed',
  RESOURCE_DEACTIVATED: 'Resource deactivated',
  RESOURCE_REACTIVATED: 'Resource reactivated',
} as const;

export interface AuditEntry {
  id: number;
  actor: string;
  /** The account's sign-in name. Unlike the display name, its owner cannot change it. */
  username: string;
  action: keyof typeof AUDIT_ACTIONS;
  target: string;
  occurredAt: string;
}
