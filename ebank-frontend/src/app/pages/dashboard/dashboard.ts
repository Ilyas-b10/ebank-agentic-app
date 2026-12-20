import { DatePipe } from '@angular/common';
import { Component, computed, DestroyRef, inject } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, debounceTime, filter, forkJoin, map, of, startWith, switchMap } from 'rxjs';
import { AccountType, BankAccount } from '../../core/models/account.model';
import { Customer } from '../../core/models/customer.model';
import { LoadState } from '../../core/models/state.model';
import { AccountService } from '../../core/services/account.service';
import { AnalyticsService } from '../../core/services/analytics.service';
import { CustomerService } from '../../core/services/customer.service';
import { ACCOUNT_TYPE_LABELS, formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { BalanceChart } from '../../shared/balance-chart';
import { CreditStatsPanel } from '../../shared/credit-stats-panel';
import { ErrorAlert } from '../../shared/error-alert';
import { OperationsAnalyticsPanel } from '../../shared/operations-analytics-panel';
import { Skeleton } from '../../shared/skeleton';

interface DashboardData {
  customers: Customer[];
  accounts: BankAccount[];
}

/** Ordre et couleur fixes par type (la couleur ne change pas selon l'ordre de reception des comptes). */
const ACCOUNT_TYPES: { type: AccountType; color: string }[] = [
  { type: 'CURRENT_ACCOUNT', color: '#10b981' },
  { type: 'SAVING_ACCOUNT', color: '#3b82f6' },
];

interface StatCard {
  label: string;
  value: string;
  unit?: string;
  hint: string;
  icon: string;
  tone: 'emerald' | 'navy' | 'amber' | 'violet';
}

@Component({
  selector: 'app-dashboard',
  imports: [RouterLink, DatePipe, Skeleton, ErrorAlert, BalanceChart, CreditStatsPanel, OperationsAnalyticsPanel],
  templateUrl: './dashboard.html',
})
export class Dashboard {
  private readonly customerService = inject(CustomerService);
  private readonly accountService = inject(AccountService);
  private readonly analytics = inject(AnalyticsService);
  /** true = rechargement silencieux (operation recue en temps reel) : les chiffres restent affiches. */
  private readonly reload$ = new BehaviorSubject<boolean>(false);

  protected readonly today = new Date();

  protected readonly state = toSignal(
    this.reload$.pipe(
      switchMap((silent) => {
        const load$ = forkJoin({
          customers: this.customerService.getCustomers(silent),
          accounts: this.accountService.getAccounts(silent),
        }).pipe(
          map((data): LoadState<DashboardData> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) =>
            of<LoadState<DashboardData>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) }),
          ),
        );
        return silent
          ? load$.pipe(filter((s) => s.status === 'LOADED'))
          : load$.pipe(startWith<LoadState<DashboardData>>({ status: 'LOADING', data: null, errorMessage: null }));
      }),
    ),
    { requireSync: true },
  );

  constructor() {
    // soldes et nombre d'operations a jour a chaque operation recue en temps reel (SSE analytics-service)
    this.analytics.operations$
      .pipe(debounceTime(600), takeUntilDestroyed(inject(DestroyRef)))
      .subscribe(() => this.reload$.next(true));
  }

  protected readonly stats = computed<StatCard[]>(() => {
    const data = this.state().data;
    if (!data) return [];
    const total = data.accounts.reduce((sum, a) => sum + a.balance, 0);
    const operations = data.accounts.reduce((sum, a) => sum + (a.accountOperations?.length ?? 0), 0);
    const average = data.accounts.length ? total / data.accounts.length : 0;
    return [
      { label: 'Clients', value: String(data.customers.length), hint: 'enregistrés', icon: 'bi-people-fill', tone: 'navy' },
      { label: 'Comptes', value: String(data.accounts.length), hint: 'courants et épargne', icon: 'bi-wallet2', tone: 'emerald' },
      { label: 'Solde total', value: new Intl.NumberFormat('fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(total), unit: 'MAD', hint: `moyenne ${formatMoney(average)}`, icon: 'bi-cash-stack', tone: 'amber' },
      { label: 'Opérations', value: String(operations), hint: 'débits et crédits', icon: 'bi-arrow-left-right', tone: 'violet' },
    ];
  });

  /** Soldes par type de compte : total, nombre de comptes et part du solde global (types sans compte omis). */
  protected readonly chart = computed(() => {
    const accounts = this.state().data?.accounts ?? [];
    const all = accounts.reduce((sum, a) => sum + a.balance, 0);
    const rows = ACCOUNT_TYPES.map(({ type, color }) => {
      const ofType = accounts.filter((a) => a.type === type);
      const total = ofType.reduce((sum, a) => sum + a.balance, 0);
      return { type, label: ACCOUNT_TYPE_LABELS[type], color, total, count: ofType.length,
        share: all ? Math.round((total / all) * 100) : 0 };
    }).filter((r) => r.count > 0);
    return {
      rows,
      labels: rows.map((r) => r.label),
      values: rows.map((r) => r.total),
      colors: rows.map((r) => r.color),
    };
  });

  protected readonly topAccounts = computed(() =>
    [...(this.state().data?.accounts ?? [])].sort((a, b) => b.balance - a.balance).slice(0, 5),
  );

  protected readonly typeLabels = ACCOUNT_TYPE_LABELS;
  protected readonly formatMoney = formatMoney;

  protected retry(): void {
    this.reload$.next(false);
  }
}
