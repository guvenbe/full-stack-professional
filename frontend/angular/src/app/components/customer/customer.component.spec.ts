import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ConfirmationService, MessageService } from 'primeng/api';
import { of, Subject } from 'rxjs';
import { CustomerComponent } from './customer.component';
import { CustomerService } from '../../services/customer/customer.service';
import { CustomerDTO } from '../../models/customer-dto';

const customers: CustomerDTO[] = [
  { id: 1, name: 'Jane', email: 'jane@amigoscode.com', age: 30, gender: 'FEMALE' },
  { id: 2, name: 'John', email: 'john@amigoscode.com', age: 40, gender: 'MALE' }
];

describe('CustomerComponent', () => {
  let fixture: ComponentFixture<CustomerComponent>;
  let el: HTMLElement;
  let customerService: {
    findAll: ReturnType<typeof vi.fn>;
    registerCustomer: ReturnType<typeof vi.fn>;
    updateCustomer: ReturnType<typeof vi.fn>;
    deleteCustomer: ReturnType<typeof vi.fn>;
  };

  async function setup(findAll$ = of(customers)) {
    customerService = {
      findAll: vi.fn().mockReturnValue(findAll$),
      registerCustomer: vi.fn().mockReturnValue(of(undefined)),
      updateCustomer: vi.fn().mockReturnValue(of(undefined)),
      deleteCustomer: vi.fn().mockReturnValue(of(undefined))
    };
    await TestBed.configureTestingModule({
      imports: [CustomerComponent],
      providers: [
        provideRouter([]),
        MessageService,
        ConfirmationService,
        { provide: CustomerService, useValue: customerService }
      ]
    }).compileComponents();
    fixture = TestBed.createComponent(CustomerComponent);
    el = fixture.nativeElement;
    await fixture.whenStable();
  }

  it('renders one card per customer returned by the service', async () => {
    await setup();

    const cards = el.querySelectorAll('[data-testid="customer-card"]');
    expect(cards.length).toBe(2);
    expect(cards[0].textContent).toContain('Jane');
    expect(cards[1].textContent).toContain('john@amigoscode.com');
    expect(fixture.componentInstance.customers()).toEqual(customers);
  });

  it('shows a spinner while loading and the empty state afterwards', async () => {
    const response$ = new Subject<CustomerDTO[]>();
    await setup(response$);

    expect(fixture.componentInstance.loading()).toBe(true);
    expect(el.querySelector('p-progress-spinner')).not.toBeNull();

    response$.next([]);
    await fixture.whenStable();

    expect(fixture.componentInstance.loading()).toBe(false);
    expect(el.querySelector('[data-testid="no-customers"]')).not.toBeNull();
  });

  it('createCustomer() opens the drawer in create mode', async () => {
    await setup();
    const component = fixture.componentInstance;

    component.createCustomer();

    expect(component.display()).toBe(true);
    expect(component.operation()).toBe('create');
  });

  it('save() in update mode calls updateCustomer, reloads and closes the drawer', async () => {
    await setup();
    const component = fixture.componentInstance;
    component.updateCustomer(customers[0]);

    component.save({ ...customers[0], name: 'Janet' });

    expect(customerService.updateCustomer).toHaveBeenCalledWith(1, expect.objectContaining({ name: 'Janet' }));
    expect(customerService.findAll).toHaveBeenCalledTimes(2);
    expect(component.display()).toBe(false);
  });

  it('deleteCustomer() deletes after the user confirms', async () => {
    await setup();
    const confirm = vi
      .spyOn(TestBed.inject(ConfirmationService), 'confirm')
      .mockImplementation(c => { c.accept?.(); return TestBed.inject(ConfirmationService); });

    fixture.componentInstance.deleteCustomer(customers[1]);

    expect(confirm).toHaveBeenCalled();
    expect(customerService.deleteCustomer).toHaveBeenCalledWith(2);
  });
});
