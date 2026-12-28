import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { AppRole, AuthService } from './core/auth/auth.service';
import { LoadingService } from './core/services/loading.service';
import { ThemeService } from './core/services/theme.service';
import { EbLogo } from './ui/brand';
import { EbIcon, IconName } from './ui/icon';

interface NavLink {
  path: string;
  label: string;
  icon: IconName;
  /** Role requis pour voir le lien. */
  role: AppRole;
  /** Prefixes d'URL qui rendent aussi le lien actif. */
  alsoActiveOn?: string[];
  /** Actif seulement sur le chemin exact (pas sur ses sous-pages). */
  exact?: boolean;
}

/**
 * Coque de l'application (maquette « EBank, écrans clés ») : barre laterale sur ordinateur, barre d'onglets
 * en bas sur mobile. Cinq entrees par role ; les controles d'acces restent cote serveur et dans les gardes.
 */
@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, EbLogo, EbIcon],
  templateUrl: './app.html',
})
export class App {
  protected readonly loading = inject(LoadingService);
  protected readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  constructor() {
    inject(ThemeService); // mode clair impose
  }

  private readonly allLinks: NavLink[] = [
    { path: '/', label: 'Tableau de bord', icon: 'dashboard', role: 'CONSEILLER', exact: true },
    { path: '/customers', label: 'Clients', icon: 'users', role: 'CONSEILLER' },
    { path: '/accounts', label: 'Comptes', icon: 'wallet', role: 'CONSEILLER' },
    { path: '/credits', label: 'Crédits', icon: 'document', role: 'CONSEILLER' },
    { path: '/bot', label: 'Assistant', icon: 'chat', role: 'CONSEILLER' },
    { path: '/mon-espace', label: 'Accueil', icon: 'home', role: 'CLIENT' },
    { path: '/mes-comptes', label: 'Comptes', icon: 'wallet', role: 'CLIENT', exact: true, alsoActiveOn: ['/mes-comptes/releves'] },
    { path: '/mes-comptes/virement', label: 'Virement', icon: 'transfer', role: 'CLIENT' },
    { path: '/simulateur', label: 'Crédit', icon: 'credit', role: 'CLIENT', alsoActiveOn: ['/mes-demandes'] },
    { path: '/assistant', label: 'Assistant', icon: 'chat', role: 'CLIENT' },
  ];

  /** Menu adapte au role de l'utilisateur connecte. */
  protected readonly links = computed(() => this.allLinks.filter((link) => this.auth.roles().includes(link.role)));

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => e.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );

  protected readonly initials = computed(() =>
    this.auth
      .displayName()
      .split(/\s+/)
      .filter(Boolean)
      .slice(0, 2)
      .map((w) => w.charAt(0).toUpperCase())
      .join(''),
  );

  protected isActive(link: NavLink): boolean {
    const path = (this.url() ?? '/').split(/[?#]/)[0];
    const matches = (prefix: string) => path === prefix || (prefix !== '/' && path.startsWith(prefix + '/'));
    return (link.exact ? path === link.path : matches(link.path)) || (link.alsoActiveOn ?? []).some(matches);
  }
}
