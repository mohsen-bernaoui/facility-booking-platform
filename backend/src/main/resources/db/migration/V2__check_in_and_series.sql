alter table booking add column checked_in_at timestamptz;
-- Bookings made together as a weekly series share one id.
alter table booking add column series_id uuid;
alter table booking drop constraint booking_status_check;
alter table booking add constraint booking_status_check check (status in ('CONFIRMED', 'CANCELLED', 'RELEASED'));
-- Bookings that started before check-in existed must not be released for lacking one.
update booking set checked_in_at = starts_at where starts_at <= now();
create index booking_awaiting_check_in_idx on booking (starts_at) where status = 'CONFIRMED' and checked_in_at is null;
create index booking_series_idx on booking (series_id) where series_id is not null;
