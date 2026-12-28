import { Component } from '@angular/core';
import { MenuItem } from 'primeng/api';
import { AvatarModule } from 'primeng/avatar';
import { MenuItemComponent } from '../menu-item/menu-item.component';

@Component({
  selector: 'app-menu-bar',
  imports: [AvatarModule, MenuItemComponent],
  templateUrl: './menu-bar.component.html'
})
export class MenuBarComponent {
  readonly menu: MenuItem[] = [
    { label: 'Home', icon: 'pi pi-home' },
    { label: 'Customers', icon: 'pi pi-users', routerLink: '/customers' },
    { label: 'Activity', icon: 'pi pi-bell', routerLink: '/activity' },
    { label: 'Settings', icon: 'pi pi-cog' }
  ];
}
