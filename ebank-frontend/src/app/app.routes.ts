import { Routes } from '@angular/router';

export const routes: Routes = [
  {
    path: '',
    title: 'Tableau de bord · EBank',
    loadComponent: () => import('./pages/dashboard/dashboard').then((m) => m.Dashboard),
  },
  {
    path: 'customers',
    title: 'Clients · EBank',
    loadComponent: () => import('./pages/customers/customers').then((m) => m.Customers),
  },
  {
    path: 'accounts',
    title: 'Comptes · EBank',
    loadComponent: () => import('./pages/accounts/accounts').then((m) => m.Accounts),
  },
  {
    path: 'accounts/:id',
    title: 'Détail du compte · EBank',
    loadComponent: () => import('./pages/account-detail/account-detail').then((m) => m.AccountDetail),
  },
  {
    path: 'bot',
    title: 'Assistant IA · EBank',
    loadComponent: () => import('./pages/bot/bot').then((m) => m.Bot),
  },
  { path: '**', redirectTo: '' },
];
