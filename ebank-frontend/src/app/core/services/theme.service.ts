import { Injectable, signal } from '@angular/core';

export type Theme = 'light' | 'dark';

/**
 * Theme de l'application : la maquette « EBank, ecrans cles » est en mode clair uniquement.
 * Le signal reste en place pour les graphiques qui lisent le theme.
 */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  readonly theme = signal<Theme>('light').asReadonly();

  constructor() {
    document.documentElement.setAttribute('data-bs-theme', 'light');
    localStorage.removeItem('ebank-theme');
  }
}
