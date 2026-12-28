package io.github.mohsenbernaoui.booking.demo;

import io.github.mohsenbernaoui.booking.booking.Booking;
import io.github.mohsenbernaoui.booking.booking.BookingRepository;
import io.github.mohsenbernaoui.booking.booking.WaitlistService;
import io.github.mohsenbernaoui.booking.resource.Resource;
import io.github.mohsenbernaoui.booking.resource.ResourceRepository;
import io.github.mohsenbernaoui.booking.resource.ResourceType;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Sample rooms and bookings for trying the app locally. Only active with the "demo" profile. */
@Component
@Profile("demo")
class DemoData implements ApplicationRunner {

    // The ids match the demo users in keycloak/realm.json.
    private static final CurrentUser EVA = new CurrentUser("00000000-0000-4000-8000-000000000001", "eva", "Eva Martin", false);
    private static final CurrentUser MAX = new CurrentUser("00000000-0000-4000-8000-000000000002", "max", "Max Keller", true);

    private final ResourceRepository resources;
    private final BookingRepository bookings;
    private final WaitlistService waitlist;
    private final Clock clock;

    DemoData(ResourceRepository resources, BookingRepository bookings, WaitlistService waitlist, Clock clock) {
        this.resources = resources;
        this.bookings = bookings;
        this.waitlist = waitlist;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (resources.count() > 0) {
            return;
        }
        var atlas = add("Atlas", ResourceType.ROOM, "Floor 1", 12, "Screen, video conferencing and whiteboard");
        var borealis = add("Borealis", ResourceType.ROOM, "Floor 1", 6, "Screen and whiteboard");
        var cedar = add("Cedar", ResourceType.ROOM, "Floor 2", 4, "Quiet room for calls");
        var summit = add("Summit", ResourceType.ROOM, "Floor 3", 40, "Stage, projector and microphones");
        add("Projector A", ResourceType.EQUIPMENT, "Reception", 1, "Portable 1080p projector");
        var camera = add("Camera kit", ResourceType.EQUIPMENT, "Reception", 1, "Camera, tripod and microphone");
        add("Pool car", ResourceType.EQUIPMENT, "Garage", 5, "Electric hatchback");

        // Relative to the next full hour, so there is always something coming up.
        Instant hour = clock.instant().truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(1));
        book(atlas, EVA, "Sprint planning", hour, 90);
        book(atlas, MAX, "Quarterly review", hour.plus(Duration.ofHours(3)), 60);
        book(borealis, MAX, "Hiring interview", hour.plus(Duration.ofHours(1)), 60);
        book(cedar, EVA, "Customer call", hour.plus(Duration.ofHours(2)), 30);
        book(summit, MAX, "All hands", hour.plus(Duration.ofHours(24)), 120);
        book(camera, EVA, "Product photos", hour.plus(Duration.ofHours(4)), 120);
        // Starting now, so there is something to check in to for the next 15 minutes.
        book(borealis, EVA, "Design review", clock.instant().truncatedTo(ChronoUnit.MINUTES), 45);
        weekly(cedar, EVA, "Team sync", hour.plus(Duration.ofHours(48)), 45, 4);
        // Eva wants the room Max holds for the quarterly review.
        waitlist.join(atlas.getId(), "Design critique", hour.plus(Duration.ofHours(3)), hour.plus(Duration.ofHours(4)),
                EVA);
        history(List.of(atlas, borealis, cedar, summit, camera));
    }

    private void weekly(Resource resource, CurrentUser who, String title, Instant first, int minutes, int weeks) {
        var series = UUID.randomUUID();
        for (int week = 0; week < weeks; week++) {
            var start = first.plus(Duration.ofDays(7L * week));
            bookings.save(Booking.make(resource, who, title, start, start.plus(Duration.ofMinutes(minutes)), clock.instant())
                    .inSeries(series));
        }
    }

    /**
     * Four months of finished bookings: something for the usage page to show and for the no-show model to learn
     * from. Eva forgets far more often than Max. Fixed seed.
     */
    private void history(List<Resource> used) {
        var random = new Random(7);
        var titles = List.of("Stand-up", "Planning", "Workshop", "One to one", "Demo", "Retrospective");
        Instant morning = clock.instant().truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(8));
        for (int day = 120; day >= 1; day--) {
            for (Resource resource : used) {
                if (random.nextInt(3) == 0) {
                    continue;
                }
                Instant start = morning.minus(Duration.ofDays(day)).plus(Duration.ofHours(random.nextInt(8)));
                var who = random.nextBoolean() ? EVA : MAX;
                // Made "as of" its own start, so the normal booking rules still apply.
                var booking = Booking.make(resource, who, titles.get(random.nextInt(titles.size())), start,
                        start.plus(Duration.ofMinutes(30 * (1 + random.nextInt(4)))), start);
                boolean cancelled = random.nextInt(12) == 0;
                boolean forgotten = random.nextInt(20) < (who == EVA ? 8 : 1);
                if (cancelled) {
                    booking.cancel(who, start);
                } else if (!forgotten) {
                    booking.checkIn(who, start);
                }
                // Anything left unchecked is released by the scheduled job, like any real no-show.
                bookings.save(booking);
            }
        }
    }

    private Resource add(String name, ResourceType type, String location, int capacity, String description) {
        return resources.save(new Resource(name, type, location, capacity, description));
    }

    private void book(Resource resource, CurrentUser who, String title, Instant start, int minutes) {
        bookings.save(Booking.make(resource, who, title, start, start.plus(Duration.ofMinutes(minutes)),
                clock.instant()));
    }
}
