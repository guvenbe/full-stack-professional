import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { authInterceptor } from './auth.interceptor';
import { storeUser } from '../../../testing/test-helpers';

describe('authInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        // Order matters: the real client with our interceptor, then the testing backend.
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting()
      ]
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('adds "Authorization: Bearer <token>" when a user is stored', () => {
    storeUser('my-jwt');

    http.get('http://localhost:8080/api/v1/customers').subscribe();

    const req = httpMock.expectOne('http://localhost:8080/api/v1/customers');
    expect(req.request.headers.get('Authorization')).toBe('Bearer my-jwt');
    req.flush([]);
  });

  it('also authenticates calls to the notification service', () => {
    storeUser('my-jwt');

    http.get('http://localhost:8081/api/v1/notifications').subscribe();

    const req = httpMock.expectOne('http://localhost:8081/api/v1/notifications');
    expect(req.request.headers.get('Authorization')).toBe('Bearer my-jwt');
    req.flush([]);
  });

  it('keeps existing headers (unlike the old `new HttpHeaders(...)` version)', () => {
    storeUser('my-jwt');

    http.get('/api/x', { headers: { 'X-Trace': 'abc' } }).subscribe();

    const req = httpMock.expectOne('/api/x');
    expect(req.request.headers.get('X-Trace')).toBe('abc');
    expect(req.request.headers.get('Authorization')).toBe('Bearer my-jwt');
    req.flush({});
  });

  it('leaves the request untouched when nobody is logged in', () => {
    http.get('/api/x').subscribe();

    const req = httpMock.expectOne('/api/x');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });
});
