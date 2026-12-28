<p align="center"><img src="docs/banner.gif" alt="Booking" width="800"></p>

# Facility booking: meeting rooms and shared equipment

[![CI](https://github.com/mohsen-bernaoui/facility-booking-platform/actions/workflows/ci.yml/badge.svg)](https://github.com/mohsen-bernaoui/facility-booking-platform/actions/workflows/ci.yml)

Staff find a free room or piece of equipment, book it, and see at a glance who has what. Sign-in goes through
Keycloak, the API enforces three roles, the database makes a double booking impossible, and every change is
written to an audit log.

Built with Java 17, Spring Boot 4, Spring Security, Spring Data JPA, PostgreSQL, Flyway, Keycloak, Angular 22,
Angular Material and RxJS.

![One row per resource with a day timeline, and a banner asking the organiser to check in](docs/screenshots/find.png)

| My bookings | Usage (administrator) |
| --- | --- |
| ![Upcoming bookings with check in, add to calendar and cancel actions](docs/screenshots/bookings.png) | ![Hours booked, bookings and no-shows per resource](docs/screenshots/usage.png) |
| **Taken slot: join the waiting list** | **Dark theme** |
| ![The booking panel for a busy room, offering to join the waiting list](docs/screenshots/waitlist.png) | ![The find screen in the dark theme](docs/screenshots/find-dark.png) |
| **Audit log (administrator)** | |
| ![Audit log table with person, action and date filters](docs/screenshots/audit.png) | |

## What it does

- **Find and book.** Filter by date, time, type, size and name. Each resource shows its day as a timeline and says
  in words whether the chosen time is free.
- **No double booking.** A PostgreSQL exclusion constraint rejects overlapping bookings of one resource, even when
  requests arrive at the same moment. Back-to-back bookings are allowed.
- **Check in or lose it.** Organisers check in from 10 minutes before the start until 15 minutes after. A booking
  nobody checks into is released, so the room does not sit empty on paper.
- **Weekly series.** Repeat a booking for up to 12 weeks at the same local time, across clock changes. It is all
  or nothing: if any week is taken, nothing is booked and the taken dates are listed.
- **Waiting list.** When someone else has the slot, you can queue for it. If the whole time frees up, through a
  cancellation or a missed check-in, whoever has waited longest is booked automatically. A slot that has already
  started is booked for what is left of it. You can wait for 10 times at once, and the booking limit still applies.
- **Calendar files.** Each booking downloads as an `.ics` file.
- **Usage.** Administrators see hours booked, no-shows and cancellations per resource.
- **Booking limits.** A booking lasts 15 minutes to 8 hours and starts at most a year ahead. An employee can hold
  50 upcoming bookings; managers and administrators have no cap.
- **Single sign-on.** Authorization code flow with PKCE against Keycloak. The API is a stateless resource server
  that checks each token's signature, expiry, issuer and audience.
- **Audit log.** Every change made through the API is written in the same transaction as its entry, under the
  account's username as well as its display name. The API has no way to edit or delete entries.
- Light and dark theme, keyboard operable, checked with axe against WCAG 2.2 AA rules.

## Still coming?

![A question asking the organiser whether they are still coming, with a button to cancel](docs/screenshots/still-coming.png)

Rooms that are booked and left empty cost the people who could have used them. A small logistic regression, written
in Java, learns from a year of finished bookings who tends not to turn up: the organiser's record, how far ahead the
booking was made, the day and hour, its length, whether it repeats and what kind of resource it is. When the next
booking within a day is clearly likelier than usual to be forgotten, its organiser is asked whether they are still
coming. Nobody is shown a score, and nobody else is told.

Measured in the tests on invented bookings (40 people with their own habits), 1,000 bookings not used for training:

| | This model | The person's own record | The overall rate |
| --- | --- | --- | --- |
| Ranks a missed booking above an attended one | 75.5% | 73.1% | 50% |

It asked about 155 of the 1,000; 53% of those were missed, against 21% of all bookings, which covers 39% of the
missed ones. The model is only slightly better than each person's own record, which says where most of the signal is.
Real offices will differ, and it needs 100 finished bookings before it asks anything.

## Who can do what

| | Employee | Manager | Administrator |
| --- | :---: | :---: | :---: |
| Find, book, repeat weekly, check in, export to a calendar | Yes | Yes | Yes |
| Cancel their own bookings and join the waiting list | Yes | Yes | Yes |
| See what every booking is for, and cancel anyone's | | Yes | Yes |
| Hold more than 50 upcoming bookings | | Yes | Yes |
| Add, change and deactivate rooms and equipment | | | Yes |
| Usage report and audit log | | | Yes |

The API enforces each row; the screens only hide what you cannot use.

## Run it

You need Docker.

```bash
docker compose up --build
```

Open http://localhost:4300 and sign in. The first start takes a few minutes while Keycloak imports its realm.

| User | Password | Role |
| --- | --- | --- |
| `eva` | `demo1234` | Employee |
| `max` | `demo1234` | Manager |
| `ada` | `demo1234` | Administrator |

The users, passwords and `admin`/`admin` Keycloak console login are for running this on your own machine. Keycloak
runs in development mode here; do not put this compose file on a server.

API documentation: http://localhost:8082/swagger-ui.html

## How it fits together

```mermaid
flowchart LR
    B[Angular app] -- sign in, PKCE --> K[Keycloak]
    B -- /api with access token --> N[nginx]
    N --> A[Spring Boot API]
    A -- public keys --> K
    A --> P[(PostgreSQL)]
```

| Folder | Contents |
| --- | --- |
| `backend/` | Spring Boot API, Flyway migrations, tests |
| `frontend/` | Angular app and its nginx configuration |
| `keycloak/` | Realm with the client, roles and demo users |
| `e2e/` | Playwright tests that sign in through Keycloak |

## Decisions worth a look

- **The database owns the overlap rule.** Checking for a clash in Java and then inserting leaves a gap that two
  requests can both pass through. The exclusion constraint in [`V1__schema.sql`](backend/src/main/resources/db/migration/V1__schema.sql)
  has no such gap; the API turns the violation into `409 Conflict`. Bookings of one resource also take a row lock,
  because a burst of overlapping inserts would otherwise deadlock on the constraint and tie up every connection.
- **The screen is never the guard.** Hiding a button is a convenience. Every rule is enforced by the API and tested
  there.
- **One lock order.** Cancelling can hand the slot to someone waiting, so booking, cancelling and releasing all
  lock the resource first. A newcomer cannot slip in between a cancellation and the person who was queueing, and
  two of these operations cannot deadlock each other.
- **Titles are private.** Everyone sees that a slot is taken and by whom; only the organiser, managers and
  administrators see what for.
- **Search that cannot fall behind.** The find screen debounces typing and uses `switchMap`, so a slow answer to an
  old question never overwrites a newer one. See [`live-search.ts`](frontend/src/app/core/live-search.ts).
- **Resources are deactivated, not deleted,** so past bookings and the audit log keep making sense.

## Tests

```bash
cd backend && ./mvnw verify          # needs Docker for PostgreSQL
cd frontend && npm ci && npx ng test --watch=false
cd e2e && npm ci && npx playwright install chromium && npx playwright test   # with the stack running
```

The backend tests include bursts of 60 simultaneous requests for one slot (exactly one succeeds each time), tokens with the wrong
issuer, audience, expiry or signing key, and each role against the endpoints it must not reach. They also cover release after a missed check-in, series
clashes and a clock change, who the waiting list books when a slot frees up, and escaping in calendar files. GitHub Actions runs
all three suites and then publishes `booking-api` and `booking-web` images to GitHub Container Registry.

## Limits

This is a portfolio project, not a product. There are no email notifications, so a booking made from the waiting list just appears under Bookings, and "Still coming?" is only asked on screen. There is no two-way calendar sync: the
`.ics` file is a one-off copy, so cancelling a booking does not remove it from a calendar. The web app expects Keycloak at `http://localhost:8180`, so deploying it elsewhere means changing that
address and using a production Keycloak setup with TLS.

## License

[MIT](LICENSE)
