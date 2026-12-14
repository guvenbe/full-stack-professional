import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ManageCustomerComponent } from './manage-customer.component';

describe('ManageCustomerComponent', () => {
  let fixture: ComponentFixture<ManageCustomerComponent>;
  let component: ManageCustomerComponent;

  const submitButton = (): HTMLButtonElement =>
    [...fixture.nativeElement.querySelectorAll('button')].find(
      (b: HTMLButtonElement) => b.textContent?.includes('Submit')
    );

  beforeEach(async () => {
    fixture = TestBed.createComponent(ManageCustomerComponent);
    component = fixture.componentInstance;
    await fixture.whenStable();
  });

  describe('create mode', () => {
    it('requires name, email, age, password and gender', async () => {
      expect(component.form.invalid).toBe(true);
      expect(submitButton().disabled).toBe(true);

      component.form.patchValue({ name: 'Jane', email: 'jane@amigoscode.com', age: 30 });
      expect(component.form.invalid).toBe(true); // password + gender still missing

      component.form.patchValue({ password: 'secret', gender: 'FEMALE' });
      await fixture.whenStable();
      expect(component.form.valid).toBe(true);
      expect(submitButton().disabled).toBe(false);
    });

    it('rejects an invalid email and a non-positive age', () => {
      component.form.patchValue({ email: 'nope', age: 0 });
      expect(component.form.controls.email.hasError('email')).toBe(true);
      expect(component.form.controls.age.hasError('min')).toBe(true);
    });

    it('shows password and gender fields', () => {
      expect(fixture.nativeElement.querySelector('#customer-password')).not.toBeNull();
      expect(fixture.nativeElement.querySelector('p-select')).not.toBeNull();
    });

    it('emits the full registration request on submit', () => {
      const save = vi.fn();
      component.save.subscribe(save);
      component.form.setValue({
        name: 'Jane', email: 'jane@amigoscode.com', age: 30, password: 'secret', gender: 'FEMALE'
      });

      component.onSubmit();

      expect(save).toHaveBeenCalledWith({
        id: undefined, name: 'Jane', email: 'jane@amigoscode.com', age: 30, password: 'secret', gender: 'FEMALE'
      });
    });
  });

  describe('update mode', () => {
    beforeEach(async () => {
      fixture.componentRef.setInput('operation', 'update');
      fixture.componentRef.setInput('customer', { id: 5, name: 'John', email: 'john@amigoscode.com', age: 40 });
      await fixture.whenStable();
    });

    it('pre-fills the form from the customer input and is valid without password/gender', () => {
      expect(component.form.controls.name.value).toBe('John');
      expect(component.form.valid).toBe(true);
      expect(fixture.nativeElement.querySelector('#customer-password')).toBeNull();
    });

    it('emits only updatable fields plus the id', () => {
      const save = vi.fn();
      component.save.subscribe(save);
      component.form.patchValue({ name: 'Johnny' });

      component.onSubmit();

      expect(save).toHaveBeenCalledWith({ id: 5, name: 'Johnny', email: 'john@amigoscode.com', age: 40 });
    });
  });

  it('does not emit when the form is invalid', () => {
    const save = vi.fn();
    component.save.subscribe(save);
    component.onSubmit();
    expect(save).not.toHaveBeenCalled();
    expect(component.form.controls.name.touched).toBe(true);
  });
});
