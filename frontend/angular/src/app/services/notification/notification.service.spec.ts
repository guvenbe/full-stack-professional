import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { NotificationService } from './notification.service';
import { Notification } from '../../models/notification';
import { contractNotifications } from '../../../testing/notification-contract';

const URL = 'http://localhost:8081/api/v1/notifications';

// a real notification-service response, from the shared contracts/ fixture
const notification: Notification = contractNotifications[0];

describe('NotificationService', () => {
  let service: NotificationService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(NotificationService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('returns a plain JSON array as-is', () => {
    let result: Notification[] = [];
    service.findAll().subscribe(n => (result = n));
    httpMock.expectOne(URL).flush([notification]);
    expect(result).toEqual([notification]);
  });

  it('unwraps a Spring Page ({ content: [...] })', () => {
    let result: Notification[] = [];
    service.findAll().subscribe(n => (result = n));
    httpMock.expectOne(URL).flush({ content: [notification], totalElements: 1, number: 0, size: 20 });
    expect(result).toEqual([notification]);
  });
});
