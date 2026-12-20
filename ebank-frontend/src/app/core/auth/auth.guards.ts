import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AppRole, AuthService } from './auth.service';

/**
 * Garde par role : l'utilisateur est deja connecte (autoLoginPartialRoutesGuard s'execute avant).
 * Mauvais role : page "acces refuse". Le serveur applique de toute facon les memes regles.
 */
export function roleGuard(role: AppRole): CanActivateFn {
  return () => {
    const auth = inject(AuthService);
    return auth.hasRole(role) ? true : inject(Router).parseUrl('/acces-refuse');
  };
}

/** Racine "/" : le tableau de bord est celui du conseiller ; un client est envoye vers son espace. */
export const homeGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.isAdvisor() ? true : inject(Router).parseUrl(auth.homePath());
};
