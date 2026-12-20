import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, LOCALE_ID, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, withComponentInputBinding, withViewTransitions } from '@angular/router';
import { provideAuth, withAppInitializerAuthCheck } from 'angular-auth-oidc-client';
import { routes } from './app.routes';
import { authConfig } from './core/auth/auth.config';
import { authTokenInterceptor } from './core/auth/auth-token.interceptor';
import { loadingInterceptor } from './core/interceptors/loading.interceptor';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // withViewTransitions : transitions animees entre les pages (View Transitions API)
    provideRouter(routes, withViewTransitions(), withComponentInputBinding()),
    // OIDC Keycloak : traitement du retour de connexion (?code=...) au demarrage de l'application
    provideAuth(authConfig, withAppInitializerAuthCheck()),
    provideHttpClient(withInterceptors([authTokenInterceptor, loadingInterceptor])),
    { provide: LOCALE_ID, useValue: 'fr-FR' },
  ],
};
