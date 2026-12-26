package io.github.mohsenbernaoui.booking.booking;

public enum BookingStatus {
    CONFIRMED, CANCELLED,
    /** Nobody checked in, so the slot was given back. */
    RELEASED
}
