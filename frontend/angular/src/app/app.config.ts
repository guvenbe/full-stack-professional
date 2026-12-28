import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter } from '@angular/router';
import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { providePrimeNG } from 'primeng/config';
import { ConfirmationService, MessageService } from 'primeng/api';

import { routes } from './app.routes';
import { AppPreset } from './theme';
import { authInterceptor } from './services/interceptor/auth.interceptor';
import { environment } from '../environments/environment';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes),
    provideHttpClient(withFetch(), withInterceptors([authInterceptor])),
    providePrimeNG({
      ripple: true,
      theme: {
        preset: AppPreset, // Aura + blue primary (see theme.ts)
        options: { darkModeSelector: false }
      },
      ...(environment.primeNgLicenseKey ? { license: environment.primeNgLicenseKey } : {})
    }),
    MessageService,
    ConfirmationService
  ]
};
