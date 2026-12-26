package io.github.mohsenbernaoui.booking.booking;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** One booking as an iCalendar (RFC 5545) file. */
final class CalendarFile {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC);

    private CalendarFile() {
    }

    static String of(Booking booking) {
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This booking is no longer on.");
        }
        var resource = booking.getResource();
        var lines = List.of(
                "BEGIN:VCALENDAR",
                "VERSION:2.0",
                "PRODID:-//Booking platform//EN",
                "BEGIN:VEVENT",
                "UID:booking-" + booking.getId() + "@booking-platform",
                "DTSTAMP:" + stamp(booking.getCreatedAt()),
                "DTSTART:" + stamp(booking.getStartsAt()),
                "DTEND:" + stamp(booking.getEndsAt()),
                "SUMMARY:" + escape(booking.getTitle()),
                "LOCATION:" + escape(resource.getName() + ", " + resource.getLocation()),
                "END:VEVENT",
                "END:VCALENDAR");
        var out = new StringBuilder();
        lines.forEach(line -> fold(line, out));
        return out.toString();
    }

    private static String stamp(Instant when) {
        return STAMP.format(when);
    }

    /** Titles are typed by people: without this, a line break could add properties to the file. */
    static String escape(String text) {
        return text.replace("\\", "\\\\")
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replace("\r\n", "\\n")
                .replace("\n", "\\n")
                .replace("\r", "\\n");
    }

    /** Lines longer than 75 bytes continue on the next line after a space, never splitting a character. */
    static void fold(String line, StringBuilder out) {
        int used = 0;
        for (int i = 0; i < line.length();) {
            int codePoint = line.codePointAt(i);
            String character = Character.toString(codePoint);
            int size = character.getBytes(StandardCharsets.UTF_8).length;
            if (used + size > 75) {
                out.append("\r\n ");
                used = 1;
            }
            out.append(character);
            used += size;
            i += Character.charCount(codePoint);
        }
        out.append("\r\n");
    }
}
