import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { switchMap, take } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from './auth.service';

/**
 * Ajoute "Authorization: Bearer <jeton>" aux appels vers la gateway uniquement
 * (jamais vers un autre domaine). La gateway verifie le jeton et le transmet aux microservices.
 */
export const authTokenInterceptor: HttpInterceptorFn = (req, next) => {
  if (!req.url.startsWith(environment.gatewayUrl)) {
    return next(req);
  }
  return inject(AuthService)
    .accessToken()
    .pipe(
      take(1),
      switchMap((token) =>
        next(token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req),
      ),
    );
};
