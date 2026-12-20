import { computed, inject, Injectable } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { OidcSecurityService } from 'angular-auth-oidc-client';
import { map, Observable, of, switchMap } from 'rxjs';

export type AppRole = 'CLIENT' | 'CONSEILLER';

interface AccessTokenPayload {
  preferred_username?: string;
  given_name?: string;
  family_name?: string;
  realm_access?: { roles?: string[] };
}

/**
 * Etat de connexion expose en signals. Les roles (claim realm_access.roles du jeton d'acces Keycloak)
 * servent a adapter l'interface ; les vrais controles d'acces sont faits cote serveur (@PreAuthorize).
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly oidc = inject(OidcSecurityService);

  private readonly session = toSignal(
    this.oidc.isAuthenticated$.pipe(
      switchMap(({ isAuthenticated }) =>
        isAuthenticated
          ? this.oidc.getAccessToken().pipe(map((token) => ({ authenticated: true, payload: decodePayload(token) })))
          : of({ authenticated: false, payload: null as AccessTokenPayload | null }),
      ),
    ),
    { initialValue: { authenticated: false, payload: null as AccessTokenPayload | null } },
  );

  readonly isAuthenticated = computed(() => this.session().authenticated);
  readonly username = computed(() => this.session().payload?.preferred_username ?? '');
  readonly displayName = computed(() => {
    const p = this.session().payload;
    const full = [p?.given_name, p?.family_name].filter(Boolean).join(' ');
    return full || p?.preferred_username || '';
  });
  readonly roles = computed(() => this.session().payload?.realm_access?.roles ?? []);
  readonly isClient = computed(() => this.roles().includes('CLIENT'));
  readonly isAdvisor = computed(() => this.roles().includes('CONSEILLER'));

  /** Jeton d'acces courant (renouvele automatiquement par la bibliotheque). */
  accessToken(): Observable<string> {
    return this.oidc.getAccessToken();
  }

  hasRole(role: AppRole): boolean {
    return this.roles().includes(role);
  }

  /** Page d'accueil selon le role. */
  homePath(): string {
    return this.isAdvisor() ? '/' : this.isClient() ? '/mon-espace' : '/acces-refuse';
  }

  login(): void {
    this.oidc.authorize();
  }

  logout(): void {
    this.oidc.logoff().subscribe();
  }
}

function decodePayload(token: string | null | undefined): AccessTokenPayload | null {
  try {
    const part = (token ?? '').split('.')[1];
    const bytes = Uint8Array.from(atob(part.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0));
    return JSON.parse(new TextDecoder().decode(bytes)) as AccessTokenPayload;
  } catch {
    return null;
  }
}
