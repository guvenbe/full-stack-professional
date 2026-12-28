import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { CustomerService } from './customer.service';
import { CustomerDTO } from '../../models/customer-dto';

const BASE = 'http://localhost:8080/api/v1/customers';

describe('CustomerService', () => {
  let service: CustomerService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(CustomerService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('findAll() GETs all customers', () => {
    const customers: CustomerDTO[] = [
      { id: 1, name: 'Jane', email: 'jane@amigoscode.com', age: 30, gender: 'FEMALE' },
      { id: 2, name: 'John', email: 'john@amigoscode.com', age: 40, gender: 'MALE' }
    ];
    let result: CustomerDTO[] = [];

    service.findAll().subscribe(c => (result = c));

    const req = httpMock.expectOne(BASE);
    expect(req.request.method).toBe('GET');
    req.flush(customers);
    expect(result).toEqual(customers);
  });

  it('registerCustomer() POSTs the new customer', () => {
    const customer = { name: 'Jane', email: 'jane@amigoscode.com', password: 'pw', age: 30, gender: 'FEMALE' as const };

    service.registerCustomer(customer).subscribe();

    const req = httpMock.expectOne(BASE);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(customer);
    req.flush(null);
  });

  it('updateCustomer() PUTs to /customers/{id}', () => {
    service.updateCustomer(7, { name: 'Janet', email: 'janet@amigoscode.com', age: 31 }).subscribe();

    const req = httpMock.expectOne(`${BASE}/7`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ name: 'Janet', email: 'janet@amigoscode.com', age: 31 });
    req.flush(null);
  });

  it('deleteCustomer() DELETEs /customers/{id}', () => {
    service.deleteCustomer(7).subscribe();

    const req = httpMock.expectOne(`${BASE}/7`);
    expect(req.request.method).toBe('DELETE');
    req.flush(null);
  });
});
