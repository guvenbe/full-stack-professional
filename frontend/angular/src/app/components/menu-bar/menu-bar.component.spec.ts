import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { MenuBarComponent } from './menu-bar.component';

describe('MenuBarComponent', () => {
  it('renders router links for Customers and Activity', async () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(MenuBarComponent);
    await fixture.whenStable();

    const links: HTMLAnchorElement[] = [...fixture.nativeElement.querySelectorAll('a')];
    const hrefs = links.map(a => [a.textContent?.trim(), a.getAttribute('href')]);
    expect(hrefs).toContainEqual(['Customers', '/customers']);
    expect(hrefs).toContainEqual(['Activity', '/activity']);
  });
});
