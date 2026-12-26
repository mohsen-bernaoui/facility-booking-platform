import {
  dayWindow,
  defaultSlot,
  localInstant,
  overlaps,
  place,
  slotEnd,
  slotError,
  timelineRange,
} from './time';

const at = (time: string) => localInstant('2026-03-02', time)!;

describe('booking times', () => {
  it('offers the next half hour, or tomorrow morning when today has run out', () => {
    expect(defaultSlot(at('09:10'))).toEqual({ date: '2026-03-02', from: '09:30', to: '10:30' });
    expect(defaultSlot(at('09:30'))).toEqual({ date: '2026-03-02', from: '10:00', to: '11:00' });
    expect(defaultSlot(at('23:40'))).toEqual({ date: '2026-03-03', from: '09:00', to: '10:00' });
  });

  it('explains what is wrong with a slot', () => {
    const now = at('09:00');
    expect(slotError(at('09:00'), at('17:00'), now)).toBeNull();
    expect(slotError(null, at('10:00'), now)).toContain('Choose');
    expect(slotError(at('10:00'), at('10:00'), now)).toContain('after the start');
    expect(slotError(at('08:00'), at('10:00'), now)).toContain('past');
    expect(slotError(at('09:00'), at('17:01'), now)).toContain('8 hours');
    expect(slotError(at('09:00'), at('09:14'), now)).toContain('15 minutes');
    expect(slotError(at('09:00'), at('09:15'), now)).toBeNull();
    const nextYear = localInstant('2027-03-04', '10:00')!;
    expect(slotError(nextYear, new Date(+nextYear + 3_600_000), now)).toContain('a year ahead');
  });

  it('lets a booking end at midnight', () => {
    expect(slotEnd('2026-03-02', '00:00')).toEqual(localInstant('2026-03-03', '00:00'));
    expect(slotEnd('2026-03-02', '23:00')).toEqual(at('23:00'));
    expect(slotError(at('23:00'), slotEnd('2026-03-02', '00:00'), at('09:00'))).toBeNull();
  });

  it('treats back-to-back slots as free', () => {
    const span = (from: string, to: string) => ({ start: +at(from), end: +at(to) });
    expect(overlaps(span('09:00', '10:00'), span('10:00', '11:00'))).toBe(false);
    expect(overlaps(span('09:00', '10:01'), span('10:00', '11:00'))).toBe(true);
  });

  it('widens the timeline to fit early and late bookings, and clips to it', () => {
    const day = dayWindow('2026-03-02')!;
    const late = { start: +at('21:00'), end: +at('22:00') };
    const range = timelineRange(day, [late]);
    expect(range).toEqual({ start: +at('07:00'), end: +at('22:00') });
    expect(place(late, range)!.left).toBeCloseTo((14 / 15) * 100);
    expect(place({ start: +at('05:00'), end: +at('06:00') }, range)).toBeNull();
  });
});
