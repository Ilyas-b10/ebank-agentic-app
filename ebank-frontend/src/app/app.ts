import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AppRole, AuthService } from './core/auth/auth.service';
import { LoadingService } from './core/services/loading.service';
import { ThemeService } from './core/services/theme.service';

interface NavLink {
  path: string;
  label: string;
  icon: string;
  exact: boolean;
  /** Role requis pour voir le lien dans le menu. */
  role: AppRole;
}

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './app.html',
})
export class App {
  protected readonly theme = inject(ThemeService);
  protected readonly loading = inject(LoadingService);
  protected readonly menuOpen = signal(false);

  protected readonly auth = inject(AuthService);

  private readonly allLinks: NavLink[] = [
    { path: '/', label: 'Tableau de bord', icon: 'bi-grid-1x2-fill', exact: true, role: 'CONSEILLER' },
    { path: '/customers', label: 'Clients', icon: 'bi-people-fill', exact: false, role: 'CONSEILLER' },
    { path: '/accounts', label: 'Comptes', icon: 'bi-wallet2', exact: false, role: 'CONSEILLER' },
    { path: '/credits', label: 'Crédits', icon: 'bi-cash-coin', exact: false, role: 'CONSEILLER' },
    { path: '/bot', label: 'Assistant IA', icon: 'bi-robot', exact: false, role: 'CONSEILLER' },
    { path: '/mon-espace', label: 'Mon espace', icon: 'bi-person-badge-fill', exact: false, role: 'CLIENT' },
    { path: '/mes-comptes', label: 'Mes comptes', icon: 'bi-wallet2', exact: false, role: 'CLIENT' },
    { path: '/mes-demandes', label: 'Mes demandes', icon: 'bi-cash-coin', exact: false, role: 'CLIENT' },
    { path: '/simulateur', label: 'Simulateur', icon: 'bi-calculator', exact: false, role: 'CLIENT' },
    { path: '/assistant', label: 'Mon assistant', icon: 'bi-stars', exact: false, role: 'CLIENT' },
  ];

  /** Menu adapte au role de l'utilisateur connecte. */
  protected readonly links = computed(() => this.allLinks.filter((link) => this.auth.roles().includes(link.role)));
}
