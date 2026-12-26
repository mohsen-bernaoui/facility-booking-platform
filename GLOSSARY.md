# Glossary

The words used in the code, the API and the screens.

**Resource**
Something that can be reserved: a **room** or a piece of **equipment**.

**Booking**
A reservation of one resource from a start time to an end time.
_Avoid_: meeting, appointment

**Organiser**
The person who made the booking.

**Slot**
A stretch of time on a resource. A slot includes its start and excludes its end, so back-to-back bookings do not overlap.

**Conflict**
Two confirmed bookings of the same resource overlapping. The system does not allow one to be created.

**Deactivated**
A resource that can no longer be booked. Its history stays.

**Audit entry**
A permanent record of who changed what and when.

**Employee / Manager / Admin**
An **employee** books and cancels their own bookings. A **manager** can also see and cancel anyone's.
An **admin** can also manage resources and read the audit log.
