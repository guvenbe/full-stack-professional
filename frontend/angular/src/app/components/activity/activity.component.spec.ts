import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { ActivityComponent, TYPE_META } from './activity.component';
import { contractNotifications as notifications } from '../../../testing/notification-contract';

const URL = 'http://localhost:8081/api/v1/notifications';

describe('ActivityComponent', () => {
  let fixture: ComponentFixture<ActivityComponent>;
  let httpMock: HttpTestingController;
  let el: HTMLElement;

  beforeEach(async () => {
    // Here we go through the real NotificationService and mock at the HTTP layer instead.
    TestBed.configureTestingModule({
      imports: [ActivityComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()]
    });
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ActivityComponent);
    el = fixture.nativeElement;
    await fixture.whenStable();
  });

  afterEach(() => httpMock.verify());

  it('renders one timeline item per notification, newest first', async () => {
    httpMock.expectOne(URL).flush({ content: notifications }); // Spring Page shape
    await fixture.whenStable();

    const items = el.querySelectorAll<HTMLElement>('[data-testid="notification-item"]');
    expect(items.length).toBe(3);
    // newest first: PROFILE_UPDATED (11:00), WELCOME (10:00), GOODBYE (09:00)
    expect([...items].map(i => i.dataset['type'])).toEqual(['PROFILE_UPDATED', 'WELCOME', 'GOODBYE']);
    expect(items[0].textContent).toContain('Your profile was updated');
    expect(items[0].textContent).toContain('Updated');
    expect(items[1].textContent).toContain('Welcome to Amigoscode, Jamila!');
    expect(items[1].textContent).toContain('Registered');
    expect(items[1].textContent).toContain('jamila@amigoscode.com');
    expect(items[2].textContent).toContain('Deleted');
  });

  it('has a label for every type the real notification-service returns (contract guard)', () => {
    httpMock.expectOne(URL).flush([]);
    // The fixture is the shared contracts/notification-response.example.json.
    const apiTypes = [...new Set(notifications.map(n => n.type))];
    expect(apiTypes.length).toBe(3); // the fixture covers every NotificationType
    for (const type of apiTypes) {
      expect(Object.keys(TYPE_META), `no label for API type ${type}`).toContain(type);
    }
  });

  it('shows the empty state when there is no activity', async () => {
    httpMock.expectOne(URL).flush([]);
    await fixture.whenStable();

    expect(el.querySelector('[data-testid="activity-empty"]')).not.toBeNull();
    expect(el.querySelector('p-timeline')).toBeNull();
  });

  it('shows an error message when the request fails', async () => {
    httpMock.expectOne(URL).flush(null, { status: 503, statusText: 'Service Unavailable' });
    await fixture.whenStable();

    expect(fixture.componentInstance.error()).toContain('503');
    expect(el.querySelector('[data-testid="activity-error"]')).not.toBeNull();
  });

  it('reloads when Refresh is clicked', async () => {
    httpMock.expectOne(URL).flush([]);
    await fixture.whenStable();

    const refresh = [...el.querySelectorAll('button')].find(b => b.textContent?.includes('Refresh'))!;
    refresh.click();

    httpMock.expectOne(URL).flush(notifications);
    await fixture.whenStable();
    expect(el.querySelectorAll('[data-testid="notification-item"]').length).toBe(3);
  });
});
