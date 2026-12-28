import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { CheckInBanner } from './check-in-banner';

describe('CheckInBanner', () => {
  const booking = (id: number, remind: boolean) => ({
    id,
    resource: 'Atlas',
    title: `Meeting ${id}`,
    startsAt: '2027-01-04T10:00:00Z',
    endsAt: '2027-01-04T11:00:00Z',
    canCheckIn: false,
    remind,
  });

  it('asks about the next booking likely to be forgotten, and only that one', async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(CheckInBanner);
    TestBed.tick();
    TestBed.inject(HttpTestingController)
      .expectOne('/api/bookings/mine')
      .flush({ items: [booking(1, false), booking(2, true), booking(3, true)] });
    await fixture.whenStable();

    const banners = fixture.nativeElement.querySelectorAll('section');
    expect(banners.length).toBe(1);
    expect(banners[0].textContent.replace(/\s+/g, ' ')).toContain('Still coming? Meeting 2 in Atlas');
  });
});
