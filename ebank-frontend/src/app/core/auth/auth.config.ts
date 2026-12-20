import { LogLevel, PassedInitialConfig } from 'angular-auth-oidc-client';
import { environment } from '../../../environments/environment';

/**
 * OpenID Connect avec Keycloak : flux code + PKCE (client public, aucun secret dans le navigateur),
 * renouvellement du jeton par refresh token.
 */
export const authConfig: PassedInitialConfig = {
  config: {
    authority: environment.auth.authority,
    clientId: environment.auth.clientId,
    redirectUrl: window.location.origin,
    postLogoutRedirectUri: window.location.origin,
    scope: 'openid profile email',
    responseType: 'code',
    silentRenew: true,
    useRefreshToken: true,
    renewTimeBeforeTokenExpiresInSeconds: 30,
    // Le jeton est ajoute par notre intercepteur (authTokenInterceptor), pas par celui de la bibliotheque.
    secureRoutes: [],
    logLevel: environment.production ? LogLevel.Error : LogLevel.Warn,
  },
};
