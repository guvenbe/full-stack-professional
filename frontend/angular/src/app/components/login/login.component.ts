import { Component, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { AvatarModule } from 'primeng/avatar';
import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';
import { MessageModule } from 'primeng/message';
import { AuthenticationService } from '../../services/authentication/authentication.service';
import { storeAuthenticatedUser } from '../../services/auth-storage';

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, AvatarModule, ButtonModule, InputTextModule, MessageModule],
  templateUrl: './login.component.html',
  styleUrl: './login.component.scss'
})
export class LoginComponent {
  private readonly authenticationService = inject(AuthenticationService);
  private readonly router = inject(Router);

  readonly errorMsg = signal('');
  readonly submitting = signal(false);

  readonly form = inject(NonNullableFormBuilder).group({
    username: ['', [Validators.required, Validators.email]],
    password: ['', Validators.required]
  });

  login(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.errorMsg.set('');
    this.submitting.set(true);
    this.authenticationService.login(this.form.getRawValue()).subscribe({
      next: authenticationResponse => {
        storeAuthenticatedUser(authenticationResponse);
        this.submitting.set(false);
        this.router.navigate(['customers']);
      },
      error: (err: HttpErrorResponse) => {
        this.submitting.set(false);
        const unauthorized = err.status === 401 || err.error?.statusCode === 401;
        this.errorMsg.set(unauthorized
          ? 'Login and / or password is incorrect'
          : 'Something went wrong, please try again later');
      }
    });
  }

  register(): void {
    this.router.navigate(['register']);
  }
}
