import { Routes } from '@angular/router';
import { accessGuard } from './services/guard/access.guard';

export const routes: Routes = [
  { path: '', redirectTo: 'login', pathMatch: 'full' },
  {
    path: 'login',
    loadComponent: () => import('./components/login/login.component').then(m => m.LoginComponent)
  },
  {
    path: 'register',
    loadComponent: () => import('./components/register/register.component').then(m => m.RegisterComponent)
  },
  {
    path: 'customers',
    canActivate: [accessGuard],
    loadComponent: () => import('./components/customer/customer.component').then(m => m.CustomerComponent)
  },
  {
    path: 'activity',
    canActivate: [accessGuard],
    loadComponent: () => import('./components/activity/activity.component').then(m => m.ActivityComponent)
  },
  { path: '**', redirectTo: 'login' }
];
