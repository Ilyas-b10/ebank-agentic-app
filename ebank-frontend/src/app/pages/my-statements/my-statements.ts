import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, startWith, Subject, switchMap } from 'rxjs';
import { AccountType } from '../../core/models/account.model';
import { shortAccountId } from '../../core/models/my-account.model';
import { LoadState } from '../../core/models/state.model';
import { MonthlyStatement, monthLabel, StatementDetail, StatementLine } from '../../core/models/statement.model';
import { StatementService } from '../../core/services/statement.service';
import { formatAmount, formatSigned } from '../../core/utils/amount';
import { saveBlob } from '../../core/utils/download';
import { ACCOUNT_TYPE_LABELS } from '../../core/utils/format';
import { isServiceUnavailable, toErrorMessage } from '../../core/utils/http-error';
import { ChipOption, EbChipGroup } from '../../ui/chip-group';
import { EbIcon } from '../../ui/icon';
import { EbOverlay } from '../../ui/overlay';
import { EbStateMessage } from '../../ui/state-message';

const LOADING = { status: 'LOADING', data: null, errorMessage: null } as const;

function failed<T>(err: unknown): LoadState<T> {
  return { status: 'ERROR', data: null, errorMessage: toErrorMessage(err), unavailable: isServiceUnavailable(err) };
}

/** « Mes relevés » (role CLIENT) : releves mensuels generes par le job, detail des operations et PDF. */
@Component({
  selector: 'app-my-statements',
  imports: [RouterLink, EbChipGroup, EbIcon, EbOverlay, EbStateMessage],
  templateUrl: './my-statements.html',
})
export class MyStatements {
  private readonly service = inject(StatementService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);
  private readonly open$ = new Subject<number | null>();

  protected readonly typeLabels = ACCOUNT_TYPE_LABELS;
  protected readonly shortId = shortAccountId;
  protected readonly month = monthLabel;
  protected readonly amount = formatAmount;

  protected readonly typeOptions: ChipOption<AccountType | 'ALL'>[] = [
    { value: 'ALL', label: 'Tous les comptes' },
    { value: 'CURRENT_ACCOUNT', label: 'Courant' },
    { value: 'SAVING_ACCOUNT', label: 'Épargne' },
  ];
  protected readonly type = signal<AccountType | 'ALL'>('ALL');

  protected readonly state = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.service.getMine().pipe(
          map((data): LoadState<MonthlyStatement[]> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of(failed<MonthlyStatement[]>(err))),
          startWith<LoadState<MonthlyStatement[]>>(LOADING),
        ),
      ),
    ),
    { requireSync: true },
  );

  protected readonly rows = computed(() =>
    (this.state().data ?? []).filter((s) => this.type() === 'ALL' || s.accountType === this.type()),
  );

  /** Releve ouvert dans le tiroir et ses operations. */
  protected readonly selected = signal<MonthlyStatement | null>(null);
  protected readonly detail = toSignal(
    this.open$.pipe(
      switchMap((id) =>
        id === null
          ? of<LoadState<StatementDetail>>(LOADING)
          : this.service.getOne(id).pipe(
              map((data): LoadState<StatementDetail> => ({ status: 'LOADED', data, errorMessage: null })),
              catchError((err) => of(failed<StatementDetail>(err))),
              startWith<LoadState<StatementDetail>>(LOADING),
            ),
      ),
    ),
    { initialValue: LOADING as LoadState<StatementDetail> },
  );

  protected readonly downloading = signal(false);
  protected readonly downloadError = signal<string | null>(null);

  protected open(s: MonthlyStatement): void {
    this.selected.set(s);
    this.downloadError.set(null);
    this.open$.next(s.id);
  }

  protected close(): void {
    this.selected.set(null);
    this.open$.next(null);
  }

  protected download(s: MonthlyStatement): void {
    if (this.downloading()) return;
    this.downloading.set(true);
    this.downloadError.set(null);
    this.service.getPdf(s.id).subscribe({
      next: (blob) => {
        saveBlob(blob, pdfFilename(s));
        this.downloading.set(false);
      },
      error: (err) => {
        this.downloadError.set(toErrorMessage(err));
        this.downloading.set(false);
      },
    });
  }

  protected signed(line: StatementLine): string {
    return formatSigned(line.type === 'CREDIT' ? line.amount : -line.amount);
  }

  protected day(iso: string): string {
    return new Intl.DateTimeFormat('fr-FR', { day: 'numeric', month: 'long' }).format(new Date(iso));
  }

  protected retry(): void {
    this.reload$.next();
  }
}

/** Meme nom que celui propose par le serveur : « releve-courant-1a2b-2026-11.pdf ». */
export function pdfFilename(s: MonthlyStatement): string {
  const type = s.accountType === 'SAVING_ACCOUNT' ? 'epargne' : 'courant';
  return `releve-${type}-${s.accountId.replace(/-/g, '').slice(-4)}-${s.month}.pdf`;
}
