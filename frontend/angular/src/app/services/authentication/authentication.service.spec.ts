import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AuthenticationService } from './authentication.service';
import { AuthenticationResponse } from '../../models/authentication-response';

describe('AuthenticationService', () => {
  let service: AuthenticationService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(AuthenticationService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('POSTs the credentials to /api/v1/auth/login and emits the response', () => {
    const response: AuthenticationResponse = {
      token: 'jwt-token',
      customerDTO: { id: 1, name: 'Jane', username: 'jane@amigoscode.com', roles: ['ROLE_USER'] }
    };
    let result: AuthenticationResponse | undefined;

    service.login({ username: 'jane@amigoscode.com', password: 'secret' }).subscribe(r => (result = r));

    const req = httpMock.expectOne('http://localhost:8080/api/v1/auth/login');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ username: 'jane@amigoscode.com', password: 'secret' });
    req.flush(response);

    expect(result).toEqual(response);
  });

  it('propagates a 401 as an error', () => {
    let status: number | undefined;

    service.login({ username: 'jane@amigoscode.com', password: 'wrong' }).subscribe({
      error: err => (status = err.status)
    });

    httpMock
      .expectOne('http://localhost:8080/api/v1/auth/login')
      .flush({ message: 'Bad credentials' }, { status: 401, statusText: 'Unauthorized' });

    expect(status).toBe(401);
  });
});
