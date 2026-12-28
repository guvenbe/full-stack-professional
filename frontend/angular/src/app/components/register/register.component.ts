import { Component, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { switchMap } from 'rxjs';
import { AvatarModule } from 'primeng/avatar';
import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';
import { MessageModule } from 'primeng/message';
import { SelectModule } from 'primeng/select';
import { CustomerService } from '../../services/customer/customer.service';
import { AuthenticationService } from '../../services/authentication/authentication.service';
import { storeAuthenticatedUser } from '../../services/auth-storage';

@Component({
  selector: 'app-register',
  imports: [ReactiveFormsModule, AvatarModule, ButtonModule, InputTextModule, MessageModule, SelectModule],
  templateUrl: './register.component.html',
  styleUrl: './register.component.scss'
})
export class RegisterComponent {
  private readonly router = inject(Router);
  private readonly customerService = inject(CustomerService);
  private readonly authenticationService = inject(AuthenticationService);

  readonly errorMsg = signal('');
  readonly genders = [
    { label: 'MALE', value: 'MALE' as const },
    { label: 'FEMALE', value: 'FEMALE' as const }
  ];

  readonly form = inject(NonNullableFormBuilder).group({
    name: ['', Validators.required],
    email: ['', [Validators.required, Validators.email]],
    age: [null as number | null, [Validators.required, Validators.min(1)]],
    password: ['', Validators.required],
    gender: [null as 'MALE' | 'FEMALE' | null, Validators.required]
  });

  login(): void {
    this.router.navigate(['login']);
  }

  createAccount(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.errorMsg.set('');
    const { name, email, age, password, gender } = this.form.getRawValue();
    this.customerService
      .registerCustomer({ name, email, password, age: age ?? undefined, gender: gender ?? undefined })
      .pipe(switchMap(() => this.authenticationService.login({ username: email, password })))
      .subscribe({
        next: authenticationResponse => {
          storeAuthenticatedUser(authenticationResponse);
          this.router.navigate(['customers']);
        },
        error: (err: HttpErrorResponse) => {
          const unauthorized = err.status === 401 || err.error?.statusCode === 401;
          this.errorMsg.set(unauthorized
            ? 'Login and / or password is incorrect'
            : err.error?.message ?? 'Registration failed, please try again');
        }
      });
  }
}
