import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { LoginComponent } from './login.component';
import { AuthenticationService } from '../../services/authentication/authentication.service';
import { AuthenticationResponse } from '../../models/authentication-response';

describe('LoginComponent', () => {
  let fixture: ComponentFixture<LoginComponent>;
  let component: LoginComponent;
  let el: HTMLElement;
  const authService = { login: vi.fn() };

  const response: AuthenticationResponse = {
    token: 'jwt',
    customerDTO: { id: 1, username: 'jane@amigoscode.com', roles: ['ROLE_USER'] }
  };

  /** Types into an input the way a user would (sets value + fires `input`). */
  function type(selector: string, value: string): void {
    const input = el.querySelector<HTMLInputElement>(selector)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
  }

  const loginButton = () =>
    [...el.querySelectorAll('button')].find(b => b.textContent?.includes('Login'))!;

  beforeEach(async () => {
    authService.login.mockReset();
    await TestBed.configureTestingModule({
      imports: [LoginComponent],
      providers: [provideRouter([]), { provide: AuthenticationService, useValue: authService }]
    }).compileComponents();

    fixture = TestBed.createComponent(LoginComponent);
    component = fixture.componentInstance;
    el = fixture.nativeElement;
    await fixture.whenStable();
  });

  it('starts invalid with a disabled Login button', () => {
    expect(component.form.invalid).toBe(true);
    expect(loginButton().disabled).toBe(true);
  });

  it('shows a validation message for an invalid email', async () => {
    type('#email', 'not-an-email');
    await fixture.whenStable();

    expect(component.form.controls.username.hasError('email')).toBe(true);
    expect(el.querySelector('[data-testid="email-error"]')?.textContent).toContain('valid email');
  });

  it('enables Login once both fields are valid', async () => {
    type('#email', 'jane@amigoscode.com');
    type('#password', 'password');
    await fixture.whenStable();

    expect(loginButton().disabled).toBe(false);
  });

  it('stores the response under "user" and navigates to /customers on success', async () => {
    authService.login.mockReturnValue(of(response));
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    type('#email', 'jane@amigoscode.com');
    type('#password', 'password');
    await fixture.whenStable();
    loginButton().click();
    await fixture.whenStable();

    expect(authService.login).toHaveBeenCalledWith({ username: 'jane@amigoscode.com', password: 'password' });
    expect(JSON.parse(localStorage.getItem('user')!)).toEqual(response);
    expect(navigate).toHaveBeenCalledWith(['customers']);
  });

  it('shows an error message on 401', async () => {
    authService.login.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 401, statusText: 'Unauthorized' }))
    );
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');

    component.form.setValue({ username: 'jane@amigoscode.com', password: 'wrong' });
    component.login();
    await fixture.whenStable();

    expect(component.errorMsg()).toBe('Login and / or password is incorrect');
    expect(el.querySelector('[data-testid="login-error"]')?.textContent).toContain('incorrect');
    expect(navigate).not.toHaveBeenCalled();
    expect(localStorage.getItem('user')).toBeNull();
  });

  it('does not call the backend when the form is invalid', () => {
    component.login();
    expect(authService.login).not.toHaveBeenCalled();
  });
});
