import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Api } from './api';

describe('Api', () => {
  function setUp() {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const api = TestBed.inject(Api);
    let changes = 0;
    api.changed.subscribe(() => changes++);
    return { api, server: TestBed.inject(HttpTestingController), changes: () => changes };
  }

  const booking = { resourceId: 7, title: 'Planning', startsAt: 'a', endsAt: 'b' };

  it('keeps track of a booking until the server answers, however it answers', () => {
    const { api, server, changes } = setUp();
    let refused = false;

    api.book(booking).subscribe({ error: () => (refused = true) });
    expect(api.booking().has(7)).toBe(true);
    server.expectOne('/api/bookings').flush({}, { status: 409, statusText: 'Conflict' });

    expect(refused).toBe(true);
    expect(api.booking().has(7)).toBe(false);
    expect(changes()).toBe(1);
  });

  it('keeps each cancellation apart', () => {
    const { api, server, changes } = setUp();

    api.cancel(1).subscribe();
    api.cancel(2).subscribe();
    server.expectOne('/api/bookings/1/cancel').flush({});

    expect([...api.cancelling()]).toEqual([2]);
    expect(changes()).toBe(1);
  });
});
