/** Everything on screen is in the viewer's time zone. The API speaks UTC instants. */
const pad = (n: number) => String(n).padStart(2, '0');

export const dateInput = (d: Date) =>
  `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;

export const timeInput = (d: Date) => `${pad(d.getHours())}:${pad(d.getMinutes())}`;

/** The instant a date and time name, or null while a field is empty or incomplete. */
export function localInstant(date: string, time: string): Date | null {
  const instant = new Date(`${date}T${time}`);
  return date && time && !Number.isNaN(instant.getTime()) ? instant : null;
}

/** An end of 00:00 means the midnight that closes the day, not the one that opens it. */
export function slotEnd(date: string, time: string): Date | null {
  return time === '00:00' ? (dayWindow(date)?.to ?? null) : localInstant(date, time);
}

/** Midnight to midnight. Adding a calendar day keeps clock changes right. */
export function dayWindow(date: string): { from: Date; to: Date } | null {
  const from = localInstant(date, '00:00');
  if (!from) {
    return null;
  }
  const to = new Date(from);
  to.setDate(to.getDate() + 1);
  return { from, to };
}

/** One hour from the next half hour, or tomorrow morning when today has run out. */
export function defaultSlot(now: Date): { date: string; from: string; to: string } {
  const start = new Date(now);
  start.setMinutes(start.getMinutes() < 30 ? 30 : 60, 0, 0);
  const end = new Date(start.getTime() + 3_600_000);
  if (dateInput(end) !== dateInput(now)) {
    const tomorrow = new Date(now);
    tomorrow.setDate(tomorrow.getDate() + 1);
    return { date: dateInput(tomorrow), from: '09:00', to: '10:00' };
  }
  return { date: dateInput(start), from: timeInput(start), to: timeInput(end) };
}

/** The API's booking rules, repeated so the screen can explain them before anything is sent. */
export function slotError(from: Date | null, to: Date | null, now: Date): string | null {
  if (!from || !to) {
    return 'Choose a date, a start time and an end time.';
  }
  if (to <= from) {
    return 'The end must be after the start.';
  }
  if (from.getTime() < now.getTime() - 60_000) {
    return 'That time is in the past. Choose a later start.';
  }
  if (from.getTime() > now.getTime() + 365 * 86_400_000) {
    return 'You can book at most a year ahead.';
  }
  if (to.getTime() - from.getTime() < 15 * 60_000) {
    return 'A booking lasts at least 15 minutes.';
  }
  if (to.getTime() - from.getTime() > 8 * 3_600_000) {
    return 'A booking can last at most 8 hours.';
  }
  return null;
}

export interface Span {
  start: number;
  end: number;
}

/** A slot includes its start and excludes its end, so back-to-back does not overlap. */
export const overlaps = (a: Span, b: Span) => a.start < b.end && b.start < a.end;

/** The hours a day's timeline shows: 07:00 to 20:00, widened to fit whatever falls outside. */
export function timelineRange(day: { from: Date; to: Date }, spans: Span[]): Span {
  const at = (hour: number) => new Date(day.from).setHours(hour, 0, 0, 0);
  let start = at(7);
  let end = at(20);
  for (const span of spans) {
    start = Math.min(start, Math.max(span.start, day.from.getTime()));
    end = Math.max(end, Math.min(span.end, day.to.getTime()));
  }
  return { start, end };
}

/** Where a span sits on the timeline, in percent; null when it is entirely outside. */
export function place(span: Span, range: Span): { left: number; width: number } | null {
  const start = Math.max(span.start, range.start);
  const end = Math.min(span.end, range.end);
  const length = range.end - range.start;
  return end > start
    ? { left: ((start - range.start) / length) * 100, width: ((end - start) / length) * 100 }
    : null;
}
