import { AsyncPipe, DatePipe } from '@angular/common';
import { Component, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, Observable, of, startWith, switchMap } from 'rxjs';
import { AccountType, BankAccount } from '../../core/models/account.model';
import { AccountListState } from '../../core/models/state.model';
import { AccountService } from '../../core/services/account.service';
import { ACCOUNT_TYPE_LABELS, formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';

/** Liste des comptes : Observable<AccountListState> affiche avec le pipe async. */
@Component({
  selector: 'app-accounts',
  imports: [AsyncPipe, DatePipe, RouterLink, Skeleton, ErrorAlert],
  templateUrl: './accounts.html',
})
export class Accounts {
  private readonly accountService = inject(AccountService);
  private readonly router = inject(Router);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  /** Query param ?customerId=... (lie par withComponentInputBinding). */
  readonly customerId = input<string>();

  protected readonly search = signal('');
  protected readonly typeFilter = signal<AccountType | 'ALL'>('ALL');
  protected readonly typeLabels = ACCOUNT_TYPE_LABELS;
  protected readonly formatMoney = formatMoney;

  protected readonly accountsState$: Observable<AccountListState> = this.reload$.pipe(
    switchMap(() =>
      this.accountService.getAccounts().pipe(
        map((data): AccountListState => ({ status: 'LOADED', data, errorMessage: null })),
        catchError((err) => of<AccountListState>({ status: 'ERROR', data: [], errorMessage: toErrorMessage(err) })),
        startWith<AccountListState>({ status: 'LOADING', data: [], errorMessage: null }),
      ),
    ),
  );

  protected filter(accounts: BankAccount[]): BankAccount[] {
    const term = this.search().trim().toLowerCase();
    const type = this.typeFilter();
    const customerId = this.customerId();
    return accounts.filter(
      (a) =>
        (type === 'ALL' || a.type === type) &&
        (!customerId || String(a.customerId) === customerId) &&
        (!term || a.id.toLowerCase().includes(term) || (a.customer?.name ?? '').toLowerCase().includes(term)),
    );
  }

  protected total(accounts: BankAccount[]): number {
    return accounts.reduce((sum, a) => sum + a.balance, 0);
  }

  protected clearCustomer(): void {
    this.router.navigate(['/accounts']);
  }

  protected retry(): void {
    this.reload$.next();
  }
}
