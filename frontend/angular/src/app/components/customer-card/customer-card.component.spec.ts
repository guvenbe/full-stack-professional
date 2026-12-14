import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CustomerCardComponent } from './customer-card.component';
import { CustomerDTO } from '../../models/customer-dto';

describe('CustomerCardComponent', () => {
  let fixture: ComponentFixture<CustomerCardComponent>;
  const jane: CustomerDTO = { id: 1, name: 'Jane', email: 'jane@amigoscode.com', age: 30, gender: 'FEMALE' };

  beforeEach(async () => {
    fixture = TestBed.createComponent(CustomerCardComponent);
    // Signal inputs are set with setInput(), not by assigning the property.
    fixture.componentRef.setInput('customer', jane);
    fixture.componentRef.setInput('customerIndex', 3);
    await fixture.whenStable();
  });

  it('renders the customer details and a 1-based badge', () => {
    const text = fixture.nativeElement.textContent;
    expect(text).toContain('Jane');
    expect(text).toContain('jane@amigoscode.com');
    expect(text).toContain('30 | FEMALE');
    expect(fixture.nativeElement.querySelector('p-badge').textContent).toContain('4');
  });

  it('derives the avatar URL from gender and index (computed signal)', () => {
    expect(fixture.componentInstance.customerImage()).toBe('https://randomuser.me/api/portraits/women/3.jpg');
    fixture.componentRef.setInput('customer', { ...jane, gender: 'MALE' });
    expect(fixture.componentInstance.customerImage()).toBe('https://randomuser.me/api/portraits/men/3.jpg');
  });

  it('emits update / delete with the customer', () => {
    const updated = vi.fn();
    const deleted = vi.fn();
    fixture.componentInstance.update.subscribe(updated);
    fixture.componentInstance.delete.subscribe(deleted);

    const buttons: HTMLButtonElement[] = [...fixture.nativeElement.querySelectorAll('button')];
    buttons.find(b => b.textContent?.includes('Update'))!.click();
    buttons.find(b => b.textContent?.includes('Delete'))!.click();

    expect(updated).toHaveBeenCalledWith(jane);
    expect(deleted).toHaveBeenCalledWith(jane);
  });
});
