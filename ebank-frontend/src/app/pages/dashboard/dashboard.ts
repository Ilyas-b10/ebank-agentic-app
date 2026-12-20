import { DatePipe } from '@angular/common';
import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, forkJoin, map, of, startWith, switchMap } from 'rxjs';
import { AccountType, BankAccount } from '../../core/models/account.model';
import { Customer } from '../../core/models/customer.model';
import { LoadState } from '../../core/models/state.model';
import { AccountService } from '../../core/services/account.service';
import { CustomerService } from '../../core/services/customer.service';
import { ACCOUNT_TYPE_LABELS, formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { BalanceChart } from '../../shared/balance-chart';
import { CreditStatsPanel } from '../../shared/credit-stats-panel';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';

interface DashboardData {
  customers: Customer[];
  accounts: BankAccount[];
}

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
  imports: [RouterLink, DatePipe, Skeleton, ErrorAlert, BalanceChart, CreditStatsPanel],
  templateUrl: './dashboard.html',
})
export class Dashboard {
  private readonly customerService = inject(CustomerService);
  private readonly accountService = inject(AccountService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  protected readonly today = new Date();

  protected readonly state = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        forkJoin({
          customers: this.customerService.getCustomers(),
          accounts: this.accountService.getAccounts(),
        }).pipe(
          map((data): LoadState<DashboardData> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) =>
            of<LoadState<DashboardData>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) }),
          ),
          startWith<LoadState<DashboardData>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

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

  protected readonly chart = computed(() => {
    const accounts = this.state().data?.accounts ?? [];
    const totals = new Map<AccountType, number>();
    for (const a of accounts) {
      totals.set(a.type, (totals.get(a.type) ?? 0) + a.balance);
    }
    const types = [...totals.keys()];
    return { labels: types.map((t) => ACCOUNT_TYPE_LABELS[t] ?? t), values: types.map((t) => totals.get(t)!) };
  });

  protected readonly topAccounts = computed(() =>
    [...(this.state().data?.accounts ?? [])].sort((a, b) => b.balance - a.balance).slice(0, 5),
  );

  protected readonly typeLabels = ACCOUNT_TYPE_LABELS;
  protected readonly formatMoney = formatMoney;

  protected retry(): void {
    this.reload$.next();
  }
}
