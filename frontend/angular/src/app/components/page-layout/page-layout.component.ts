import { Component } from '@angular/core';
import { MenuBarComponent } from '../menu-bar/menu-bar.component';
import { HeaderBarComponent } from '../header-bar/header-bar.component';

/** Shared dashboard shell (side menu + header) used by every authenticated page. */
@Component({
  selector: 'app-page-layout',
  imports: [MenuBarComponent, HeaderBarComponent],
  template: `
    <div class="flex align-items-stretch" style="min-height: 100vh;">
      <nav class="flex flex-column align-items-stretch border-right-1 col-2 border-gray-200">
        <app-menu-bar />
      </nav>
      <div class="flex flex-column flex-grow-1">
        <app-header-bar />
        <main class="main-container p-3 flex-grow-1">
          <ng-content />
        </main>
      </div>
    </div>
  `,
  styles: `
    .main-container {
      background-color: #edf2f7;
    }
  `
})
export class PageLayoutComponent {}
