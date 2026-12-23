import { Component, computed, inject, input, linkedSignal, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, combineLatest, forkJoin, map, of, startWith, switchMap } from 'rxjs';
import { LoadState } from '../../core/models/state.model';
import { MyAccount, MyAccounts as MyAccountsData, OperationFilter, shortAccountId } from '../../core/models/my-account.model';
import { MyAccountsService } from '../../core/services/my-accounts.service';
import { formatAmount, formatSigned } from '../../core/utils/amount';
import { ACCOUNT_TYPE_LABELS } from '../../core/utils/format';
import { isServiceUnavailable, toErrorMessage } from '../../core/utils/http-error';
import {
  DisplayOperation,
  groupByDay,
  longDateTime,
  monthDelta,
  OPERATION_KIND_LABELS,
  timeOf,
  withBalanceAfter,
} from '../../core/utils/operations';
import { StatementDialog } from '../../shared/statement-download';
import { EbAmount } from '../../ui/amount';
import { EbZellige } from '../../ui/brand';
import { ChipOption, EbChipGroup } from '../../ui/chip-group';
import { EbIcon, IconName } from '../../ui/icon';
import { EbOverlay } from '../../ui/overlay';
import { EbStateMessage } from '../../ui/state-message';

const KIND_ICONS: Record<DisplayOperation['kind'], IconName> = {
  DEPOSIT: 'deposit',
  WITHDRAWAL: 'withdraw',
  TRANSFER: 'transfer',
};

const MONTHS = ['janvier', 'février', 'mars', 'avril', 'mai', 'juin', 'juillet', 'août', 'septembre', 'octobre', 'novembre', 'décembre'];

function failed<T>(err: unknown): LoadState<T> {
  return { status: 'ERROR', data: null, errorMessage: toErrorMessage(err), unavailable: isServiceUnavailable(err) };
}

/**
 * « Mes comptes » (role CLIENT, maquette Main / ComptesMobile) : solde total et variation du mois, comptes,
 * operations du compte choisi groupees par jour, detail au clic, releve CSV. Donnees de /api/accounts/me :
 * le serveur ne renvoie que les comptes du client du jeton.
 */
@Component({
  selector: 'app-my-accounts',
  imports: [RouterLink, EbAmount, EbZellige, EbChipGroup, EbIcon, EbOverlay, EbStateMessage, StatementDialog],
  templateUrl: './my-accounts.html',
  styleUrl: './my-accounts.scss',
})
export class MyAccounts {
  private readonly service = inject(MyAccountsService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);
  private readonly reloadDetails$ = new BehaviorSubject<void>(undefined);

  /** Compte a ouvrir (?compte=ID), par exemple au retour d'un virement. */
  readonly compte = input<string | undefined>();

  protected readonly typeLabels = ACCOUNT_TYPE_LABELS;
  protected readonly kindLabels = OPERATION_KIND_LABELS;
  protected readonly kindIcons = KIND_ICONS;
  protected readonly shortId = shortAccountId;
  protected readonly amount = formatAmount;
  protected readonly signed = formatSigned;
  protected readonly time = timeOf;
  protected readonly longDate = longDateTime;
  protected readonly filterOptions: ChipOption<OperationFilter>[] = [
    { value: 'ALL', label: 'Toutes' },
    { value: 'CREDIT', label: 'Entrées' },
    { value: 'DEBIT', label: 'Sorties' },
  ];
  protected readonly monthStart = `1er ${MONTHS[new Date().getMonth()]}`;

  /** Comptes et solde total. */
  protected readonly state = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.service.getMine().pipe(
          map((data): LoadState<MyAccountsData> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of(failed<MyAccountsData>(err))),
          startWith<LoadState<MyAccountsData>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  /**
   * Historique de chaque compte (GET /api/accounts/me/{id}), charge une fois : il sert a la liste du compte
   * choisi et a la variation du mois sur l'ensemble des comptes.
   */
  protected readonly details = toSignal(
    combineLatest([toObservable(this.state), this.reloadDetails$]).pipe(
      switchMap(([state]) => {
        const accounts = state.data?.accounts ?? [];
        if (state.status !== 'LOADED') return of<LoadState<MyAccount[]>>({ status: 'LOADING', data: null, errorMessage: null });
        if (!accounts.length) return of<LoadState<MyAccount[]>>({ status: 'LOADED', data: [], errorMessage: null });
        return forkJoin(accounts.map((a) => this.service.getAccount(a.id))).pipe(
          map((data): LoadState<MyAccount[]> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of(failed<MyAccount[]>(err))),
          startWith<LoadState<MyAccount[]>>({ status: 'LOADING', data: null, errorMessage: null }),
        );
      }),
    ),
    { initialValue: { status: 'LOADING', data: null, errorMessage: null } as LoadState<MyAccount[]> },
  );

  /** Compte selectionne : celui de ?compte= s'il est a moi, sinon le premier. */
  protected readonly selectedId = linkedSignal<string | null>(() => {
    const accounts = this.state().data?.accounts ?? [];
    const wanted = this.compte();
    return accounts.find((a) => a.id === wanted)?.id ?? accounts[0]?.id ?? null;
  });

  protected readonly selected = computed(
    () => this.state().data?.accounts.find((a) => a.id === this.selectedId()) ?? null,
  );

  protected readonly filter = signal<OperationFilter>('ALL');
  protected readonly openOperation = signal<DisplayOperation | null>(null);
  protected readonly statementOpen = signal(false);

  /** Variation nette depuis le 1er du mois, tous comptes confondus (null tant que l'historique manque). */
  protected readonly delta = computed(() => {
    const details = this.details();
    if (details.status !== 'LOADED' || !details.data) return null;
    return monthDelta(details.data.flatMap((a) => a.operations ?? []));
  });

  /** Operations du compte choisi, avec le solde apres chacune. */
  private readonly operations = computed(() => {
    const account = this.selected();
    const detail = this.details().data?.find((a) => a.id === account?.id);
    return account && detail ? withBalanceAfter(detail.operations ?? [], account.balance) : [];
  });

  protected readonly groups = computed(() => {
    const f = this.filter();
    return groupByDay(f === 'ALL' ? this.operations() : this.operations().filter((o) => o.type === f));
  });

  protected readonly emptyTitle = computed(() => {
    const what = { ALL: 'Aucune opération', CREDIT: 'Aucune entrée', DEBIT: 'Aucune sortie' }[this.filter()];
    return `${what} sur ce compte`;
  });

  protected select(id: string): void {
    this.selectedId.set(id);
  }

  protected operationLabel(op: DisplayOperation): string {
    return op.description?.trim() || this.kindLabels[op.kind];
  }

  protected operationAria(op: DisplayOperation, day: string): string {
    return `${this.kindLabels[op.kind]}, ${this.operationLabel(op)}, ${this.signed(op.signed)} MAD, ${day} à ${this.time(op.operationDate)}`;
  }

  protected retry(): void {
    this.reload$.next();
  }

  protected retryDetails(): void {
    this.reloadDetails$.next();
  }
}
