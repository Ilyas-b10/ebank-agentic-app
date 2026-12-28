import { Routes } from '@angular/router';
import { autoLoginPartialRoutesGuard } from 'angular-auth-oidc-client';
import { homeGuard, roleGuard } from './core/auth/auth.guards';

/**
 * Toutes les pages exigent une connexion (autoLoginPartialRoutesGuard redirige vers Keycloak, puis revient
 * sur la page demandee). Les pages existantes sont reservees au conseiller ; le client a son espace.
 */
export const routes: Routes = [
  {
    path: '',
    title: 'Tableau de bord · EBank',
    canActivate: [autoLoginPartialRoutesGuard, homeGuard],
    loadComponent: () => import('./pages/dashboard/dashboard').then((m) => m.Dashboard),
  },
  {
    path: 'customers',
    title: 'Clients · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CONSEILLER')],
    loadComponent: () => import('./pages/customers/customers').then((m) => m.Customers),
  },
  {
    path: 'accounts',
    title: 'Comptes · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CONSEILLER')],
    loadComponent: () => import('./pages/accounts/accounts').then((m) => m.Accounts),
  },
  {
    path: 'accounts/releves',
    title: 'Relevés mensuels · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CONSEILLER')],
    loadComponent: () => import('./pages/statement-runs/statement-runs').then((m) => m.StatementRuns),
  },
  {
    path: 'accounts/:id',
    title: 'Détail du compte · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CONSEILLER')],
    loadComponent: () => import('./pages/account-detail/account-detail').then((m) => m.AccountDetail),
  },
  {
    path: 'credits',
    title: 'Demandes de crédit · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CONSEILLER')],
    loadComponent: () => import('./pages/credits/credits').then((m) => m.Credits),
  },
  {
    path: 'bot',
    title: 'Assistant IA · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CONSEILLER')],
    loadComponent: () => import('./pages/bot/bot').then((m) => m.Bot),
  },
  {
    path: 'mon-espace',
    title: 'Mon espace · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CLIENT')],
    loadComponent: () => import('./pages/client-home/client-home').then((m) => m.ClientHome),
  },
  {
    path: 'mes-comptes',
    title: 'Mes comptes · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CLIENT')],
    loadComponent: () => import('./pages/my-accounts/my-accounts').then((m) => m.MyAccounts),
  },
  {
    path: 'mes-comptes/virement',
    title: 'Virement · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CLIENT')],
    loadComponent: () => import('./pages/my-transfer/my-transfer').then((m) => m.MyTransfer),
  },
  {
    path: 'mes-comptes/releves',
    title: 'Mes relevés · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CLIENT')],
    loadComponent: () => import('./pages/my-statements/my-statements').then((m) => m.MyStatements),
  },
  {
    path: 'mes-demandes',
    title: 'Mes demandes · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CLIENT')],
    loadComponent: () => import('./pages/my-credits/my-credits').then((m) => m.MyCredits),
  },
  {
    path: 'mes-demandes/nouvelle',
    title: 'Nouvelle demande · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CLIENT')],
    loadComponent: () => import('./pages/credit-new/credit-new').then((m) => m.CreditNew),
  },
  {
    path: 'simulateur',
    title: 'Simulateur de crédit · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CLIENT')],
    loadComponent: () => import('./pages/credit-simulator/credit-simulator').then((m) => m.CreditSimulator),
  },
  {
    path: 'assistant',
    title: 'Mon assistant · EBank',
    canActivate: [autoLoginPartialRoutesGuard, roleGuard('CLIENT')],
    loadComponent: () => import('./pages/client-assistant/client-assistant').then((m) => m.ClientAssistant),
  },
  {
    path: 'acces-refuse',
    title: 'Accès refusé · EBank',
    canActivate: [autoLoginPartialRoutesGuard],
    loadComponent: () => import('./pages/access-denied/access-denied').then((m) => m.AccessDenied),
  },
  { path: '**', redirectTo: '' },
];
