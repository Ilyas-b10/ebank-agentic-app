import { DatePipe } from '@angular/common';
import { Component, computed, inject, input, linkedSignal, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, combineLatest, map, of, startWith, switchMap } from 'rxjs';
import { LoadState } from '../../core/models/state.model';
import {
  MyAccount,
  MyAccounts as MyAccountsData,
  OPERATION_FILTER_LABELS,
  OperationFilter,
  shortAccountId,
} from '../../core/models/my-account.model';
import { MyAccountsService } from '../../core/services/my-accounts.service';
import { ACCOUNT_TYPE_LABELS, formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';
import { StatementDownload } from '../../shared/statement-download';

/**
 * « Mes comptes » (role CLIENT) : solde total, comptes du client connecte et historique du compte choisi,
 * filtrable Dépôts / Retraits. Les donnees viennent de /api/accounts/me : le serveur ne renvoie que les comptes
 * du client du jeton (le compte d'un autre client repond 404).
 */
@Component({
  selector: 'app-my-accounts',
  imports: [DatePipe, RouterLink, Skeleton, ErrorAlert, StatementDownload],
  templateUrl: './my-accounts.html',
})
export class MyAccounts {
  private readonly service = inject(MyAccountsService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);
  private readonly reloadHistory$ = new BehaviorSubject<void>(undefined);

  /** Compte a ouvrir (?compte=ID), par exemple au retour d'un virement. */
  readonly compte = input<string | undefined>();

  protected readonly typeLabels = ACCOUNT_TYPE_LABELS;
  protected readonly filterLabels = OPERATION_FILTER_LABELS;
  protected readonly filters: OperationFilter[] = ['ALL', 'CREDIT', 'DEBIT'];
  protected readonly formatMoney = formatMoney;
  protected readonly shortId = shortAccountId;

  protected readonly state = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.service.getMine().pipe(
          map((data): LoadState<MyAccountsData> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of<LoadState<MyAccountsData>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) })),
          startWith<LoadState<MyAccountsData>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  /** Compte selectionne : celui de ?compte= s'il est a moi, sinon le premier. */
  protected readonly selectedId = linkedSignal<string | null>(() => {
    const accounts = this.state().data?.accounts ?? [];
    const wanted = this.compte();
    return accounts.find((a) => a.id === wanted)?.id ?? accounts[0]?.id ?? null;
  });

  protected readonly filter = signal<OperationFilter>('ALL');

  protected readonly history = toSignal(
    combineLatest([toObservable(this.selectedId), this.reloadHistory$]).pipe(
      switchMap(([id]) =>
        id === null
          ? of<LoadState<MyAccount>>({ status: 'LOADED', data: null, errorMessage: null })
          : this.service.getAccount(id).pipe(
              map((data): LoadState<MyAccount> => ({ status: 'LOADED', data, errorMessage: null })),
              catchError((err) => of<LoadState<MyAccount>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) })),
              startWith<LoadState<MyAccount>>({ status: 'LOADING', data: null, errorMessage: null }),
            ),
      ),
    ),
    { initialValue: { status: 'LOADING', data: null, errorMessage: null } as LoadState<MyAccount> },
  );

  protected readonly operations = computed(() => {
    const ops = this.history().data?.operations ?? [];
    const f = this.filter();
    return f === 'ALL' ? ops : ops.filter((o) => o.type === f);
  });

  protected readonly totals = computed(() => {
    const ops = this.history().data?.operations ?? [];
    return {
      deposits: ops.filter((o) => o.type === 'CREDIT').reduce((s, o) => s + o.amount, 0),
      withdrawals: ops.filter((o) => o.type === 'DEBIT').reduce((s, o) => s + o.amount, 0),
      count: ops.length,
    };
  });

  protected select(id: string): void {
    this.selectedId.set(id);
  }

  protected retry(): void {
    this.reload$.next();
  }

  protected retryHistory(): void {
    this.reloadHistory$.next();
  }
}
