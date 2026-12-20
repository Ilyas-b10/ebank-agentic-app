import { DatePipe } from '@angular/common';
import { Component, computed, inject, input, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, combineLatest, map, of, startWith, switchMap } from 'rxjs';
import { BankAccount, OperationType } from '../../core/models/account.model';
import { LoadState } from '../../core/models/state.model';
import { AccountService } from '../../core/services/account.service';
import { ACCOUNT_TYPE_LABELS, formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';

/** Detail d'un compte : GET /api/accounts/{id} renvoie le client et accountOperations. */
@Component({
  selector: 'app-account-detail',
  imports: [DatePipe, RouterLink, Skeleton, ErrorAlert],
  templateUrl: './account-detail.html',
})
export class AccountDetail {
  private readonly accountService = inject(AccountService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  /** Parametre de route :id (lie par withComponentInputBinding). */
  readonly id = input.required<string>();

  protected readonly opFilter = signal<OperationType | 'ALL'>('ALL');
  protected readonly typeLabels = ACCOUNT_TYPE_LABELS;
  protected readonly formatMoney = formatMoney;

  protected readonly state = toSignal(
    combineLatest([toObservable(this.id), this.reload$]).pipe(
      switchMap(([id]) =>
        this.accountService.getAccount(id).pipe(
          map((data): LoadState<BankAccount> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of<LoadState<BankAccount>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) })),
          startWith<LoadState<BankAccount>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { initialValue: { status: 'LOADING', data: null, errorMessage: null } as LoadState<BankAccount> },
  );

  protected readonly operations = computed(() => {
    const ops = [...(this.state().data?.accountOperations ?? [])].sort((a, b) => b.id - a.id);
    const filter = this.opFilter();
    return filter === 'ALL' ? ops : ops.filter((o) => o.type === filter);
  });

  protected readonly totals = computed(() => {
    const ops = this.state().data?.accountOperations ?? [];
    const credit = ops.filter((o) => o.type === 'CREDIT').reduce((s, o) => s + o.amount, 0);
    const debit = ops.filter((o) => o.type === 'DEBIT').reduce((s, o) => s + o.amount, 0);
    return { credit, debit, count: ops.length };
  });

  protected retry(): void {
    this.reload$.next();
  }
}
