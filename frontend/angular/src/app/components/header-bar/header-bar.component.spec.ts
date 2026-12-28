import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { HeaderBarComponent } from './header-bar.component';
import { storeUser } from '../../../testing/test-helpers';

describe('HeaderBarComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideRouter([])] }));

  it('shows the stored username and first role', async () => {
    storeUser('jwt');
    const fixture = TestBed.createComponent(HeaderBarComponent);
    await fixture.whenStable();

    expect(fixture.nativeElement.querySelector('[data-testid="header-username"]').textContent)
      .toContain('jane@amigoscode.com');
    expect(fixture.nativeElement.textContent).toContain('ROLE_USER');
  });

  it('falls back to "--" when nobody is logged in', async () => {
    const fixture = TestBed.createComponent(HeaderBarComponent);
    await fixture.whenStable();
    expect(fixture.componentInstance.username).toBe('--');
    expect(fixture.componentInstance.userRole).toBe('--');
  });
});
