import { Component, computed, effect, inject, input, output, untracked } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { InputTextModule } from 'primeng/inputtext';
import { SelectModule } from 'primeng/select';
import { ButtonModule } from 'primeng/button';
import { CustomerRegistrationRequest } from '../../models/customer-registration-request';

type Gender = 'MALE' | 'FEMALE';

@Component({
  selector: 'app-manage-customer',
  imports: [ReactiveFormsModule, InputTextModule, SelectModule, ButtonModule],
  templateUrl: './manage-customer.component.html'
})
export class ManageCustomerComponent {
  readonly customer = input<CustomerRegistrationRequest>({});
  readonly operation = input<'create' | 'update'>('create');

  readonly save = output<CustomerRegistrationRequest>();
  readonly cancelled = output<void>();

  readonly isCreate = computed(() => this.operation() === 'create');
  readonly genders: { label: string; value: Gender }[] = [
    { label: 'MALE', value: 'MALE' },
    { label: 'FEMALE', value: 'FEMALE' }
  ];

  readonly form = inject(NonNullableFormBuilder).group({
    name: ['', Validators.required],
    email: ['', [Validators.required, Validators.email]],
    age: [null as number | null, [Validators.required, Validators.min(1)]],
    password: [''],
    gender: [null as Gender | null]
  });

  constructor() {
    // Whenever the parent hands us a different customer / operation, reset the form.
    effect(() => {
      const customer = this.customer();
      const isCreate = this.isCreate();
      // untracked(): only the two inputs above are dependencies of this effect.
      untracked(() => {
        const { password, gender } = this.form.controls;
        password.setValidators(isCreate ? Validators.required : null);
        gender.setValidators(isCreate ? Validators.required : null);
        this.form.reset({
          name: customer.name ?? '',
          email: customer.email ?? '',
          age: customer.age ?? null,
          password: '',
          gender: customer.gender ?? null
        });
      });
    });
  }

  onSubmit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { name, email, age, password, gender } = this.form.getRawValue();
    const request: CustomerRegistrationRequest = {
      id: this.customer().id,
      name,
      email,
      age: age ?? undefined
    };
    if (this.isCreate()) {
      request.password = password;
      request.gender = gender ?? undefined;
    }
    this.save.emit(request);
  }
}
