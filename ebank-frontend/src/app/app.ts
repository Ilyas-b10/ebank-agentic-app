import { Component, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { LoadingService } from './core/services/loading.service';
import { ThemeService } from './core/services/theme.service';

interface NavLink {
  path: string;
  label: string;
  icon: string;
  exact: boolean;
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

  protected readonly links: NavLink[] = [
    { path: '/', label: 'Tableau de bord', icon: 'bi-grid-1x2-fill', exact: true },
    { path: '/customers', label: 'Clients', icon: 'bi-people-fill', exact: false },
    { path: '/accounts', label: 'Comptes', icon: 'bi-wallet2', exact: false },
    { path: '/bot', label: 'Assistant IA', icon: 'bi-robot', exact: false },
  ];
}
