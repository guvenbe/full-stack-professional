import { Component, inject } from '@angular/core';
import { Router } from '@angular/router';
import { MenuItem } from 'primeng/api';
import { AvatarModule } from 'primeng/avatar';
import { ButtonModule } from 'primeng/button';
import { MenuModule } from 'primeng/menu';
import { getStoredUser } from '../../services/auth-storage';

@Component({
  selector: 'app-header-bar',
  imports: [AvatarModule, ButtonModule, MenuModule],
  templateUrl: './header-bar.component.html'
})
export class HeaderBarComponent {
  private readonly router = inject(Router);
  private readonly user = getStoredUser();

  readonly username = this.user?.customerDTO?.username ?? '--';
  readonly userRole = this.user?.customerDTO?.roles?.[0] ?? '--';

  readonly items: MenuItem[] = [
    { label: 'Profile', icon: 'pi pi-user' },
    { label: 'Settings', icon: 'pi pi-cog' },
    { separator: true },
    {
      label: 'Sign out',
      icon: 'pi pi-sign-out',
      command: () => {
        localStorage.clear();
        this.router.navigate(['login']);
      }
    }
  ];
}
