import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import {
  BehaviorSubject,
  catchError,
  combineLatest,
  debounceTime,
  filter,
  forkJoin,
  interval,
  map,
  merge,
  of,
  startWith,
  switchMap,
  tap,
} from 'rxjs';
import { AnalyticsSummary, LIVE_CATEGORY_LABELS, LiveOperation, TimelinePoint } from '../../core/models/analytics.model';
import { shortAccountId } from '../../core/models/my-account.model';
import { CREDIT_CHANNEL_LABELS, CreditRequest, CreditStats } from '../../core/models/credit.model';
import { Customer } from '../../core/models/customer.model';
import { LoadState } from '../../core/models/state.model';
import { AnalyticsService } from '../../core/services/analytics.service';
import { CreditService } from '../../core/services/credit.service';
import { CustomerService } from '../../core/services/customer.service';
import { formatAmount } from '../../core/utils/amount';
import { isServiceUnavailable, toErrorMessage } from '../../core/utils/http-error';
import { ChipOption, EbChipGroup } from '../../ui/chip-group';
import { EbStateMessage } from '../../ui/state-message';
import { durationWords } from '../credit-simulator/credit-simulator';

type Period = '7D' | '30D' | 'YEAR' | 'ALL';

const ACTIVITY_MINUTES = 30;

function failed<T>(err: unknown): LoadState<T> {
  return { status: 'ERROR', data: null, errorMessage: toErrorMessage(err), unavailable: isServiceUnavailable(err) };
}

interface PendingData {
  requests: CreditRequest[];
  names: Map<number, string>;
}

/**
 * Tableau de bord conseiller (maquette ConseillerTableau) : les demandes en attente dominent, puis les decisions
 * sur une periode et l'activite des comptes minute par minute (analytics-service, flux SSE en direct).
 */
@Component({
  selector: 'app-dashboard',
  imports: [RouterLink, EbChipGroup, EbStateMessage],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.scss',
})
export class Dashboard {
  private readonly credits = inject(CreditService);
  private readonly customers = inject(CustomerService);
  private readonly analytics = inject(AnalyticsService);
  private readonly reloadPending$ = new BehaviorSubject<void>(undefined);
  private readonly reloadStats$ = new BehaviorSubject<void>(undefined);
  /** true = rafraichissement silencieux : les chiffres restent affiches pendant le chargement. */
  private readonly refreshActivity$ = new BehaviorSubject<boolean>(false);

  protected readonly today = capitalize(
    new Intl.DateTimeFormat('fr-FR', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }).format(new Date()),
  );
  protected readonly money = formatAmount;
  protected readonly words = durationWords;
  protected readonly channelLabels = CREDIT_CHANNEL_LABELS;
  protected readonly categoryLabels = LIVE_CATEGORY_LABELS;
  protected readonly shortId = shortAccountId;

  // ---- Demandes en attente ----
  protected readonly pending = toSignal(
    this.reloadPending$.pipe(
      switchMap(() =>
        forkJoin({
          requests: this.credits.getAll({ status: 'EN_ATTENTE' }),
          customers: this.customers.getCustomers().pipe(catchError(() => of<Customer[]>([]))),
        }).pipe(
          map(({ requests, customers }): LoadState<PendingData> => ({
            status: 'LOADED',
            data: {
              requests: [...requests].sort((a, b) => a.submittedAt.localeCompare(b.submittedAt)),
              names: new Map(customers.map((c) => [c.id, c.name])),
            },
            errorMessage: null,
          })),
          catchError((err) => of(failed<PendingData>(err))),
          startWith<LoadState<PendingData>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  protected readonly pendingRows = computed(() => (this.pending().data?.requests ?? []).slice(0, 6));
  protected readonly oldestWait = computed(() => {
    const oldest = this.pending().data?.requests[0];
    return oldest ? waitText(oldest.submittedAt, new Date()) : null;
  });

  // ---- Decisions ----
  protected readonly periodOptions: ChipOption<Period>[] = [
    { value: '7D', label: '7 jours' },
    { value: '30D', label: '30 jours' },
    { value: 'YEAR', label: 'Cette année' },
    { value: 'ALL', label: 'Tout' },
  ];
  protected readonly period = signal<Period>('30D');

  protected readonly stats = toSignal(
    combineLatest([toObservable(this.period), this.reloadStats$]).pipe(
      switchMap(([p]) => {
        const { from, to } = periodBounds(p, new Date());
        return this.credits.getStats(from, to).pipe(
          map((data): LoadState<CreditStats> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of(failed<CreditStats>(err))),
          startWith<LoadState<CreditStats>>({ status: 'LOADING', data: null, errorMessage: null }),
        );
      }),
    ),
    { initialValue: { status: 'LOADING', data: null, errorMessage: null } as LoadState<CreditStats> },
  );

  // ---- Activite des comptes ----
  protected readonly live = this.analytics.liveStatus;
  protected readonly recent = signal<LiveOperation[]>([]);
  protected readonly lastUpdate = signal<Date | null>(null);
  protected readonly selectedBar = signal<string | null>(null);

  protected readonly activity = toSignal(
    this.refreshActivity$.pipe(
      switchMap((silent) => {
        const to = new Date();
        const from = new Date(to.getTime() - ACTIVITY_MINUTES * 60_000);
        const load$ = this.analytics.getSummary(from, to, silent).pipe(
          tap(() => this.lastUpdate.set(new Date())),
          map((data): LoadState<AnalyticsSummary> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of(failed<AnalyticsSummary>(err))),
        );
        return silent
          ? load$.pipe(filter((s) => s.status === 'LOADED'))
          : load$.pipe(startWith<LoadState<AnalyticsSummary>>({ status: 'LOADING', data: null, errorMessage: null }));
      }),
    ),
    { initialValue: { status: 'LOADING', data: null, errorMessage: null } as LoadState<AnalyticsSummary> },
  );

  protected readonly bars = computed(() => {
    const points = this.activity().data?.timeline ?? [];
    const max = Math.max(1, ...points.map((p) => p.debitTotal + p.creditTotal));
    const selected = this.selectedBar() ?? points[points.length - 1]?.start;
    return points.map((p) => ({
      point: p,
      time: hhmm(p.start),
      debit: (p.debitTotal / max) * 100,
      credit: (p.creditTotal / max) * 100,
      selected: p.start === selected,
      aria: `${hhmm(p.start)} : ${this.describe(p)}`,
    }));
  });

  protected readonly selectedPoint = computed(() => this.bars().find((b) => b.selected) ?? null);

  protected readonly axis = computed(() => {
    const bars = this.bars();
    if (!bars.length) return [];
    return [bars[0].time, bars[Math.floor(bars.length / 2)].time, bars[bars.length - 1].time];
  });

  constructor() {
    const destroyRef = inject(DestroyRef);
    const operations$ = this.analytics.operations$.pipe(takeUntilDestroyed(destroyRef));
    operations$.subscribe((op) => this.recent.update((list) => [op, ...list].slice(0, 5)));
    // une rafale d'operations (virement = 2 evenements) ne declenche qu'un rechargement
    const onOperation$ = operations$.pipe(debounceTime(400));
    // flux coupe : actualisation toutes les 15 s ; en direct : la fenetre glisse chaque minute
    const tick$ = toObservable(this.live).pipe(
      switchMap((status) => (status === 'offline' ? interval(15_000) : interval(60_000))),
    );
    merge(onOperation$, tick$)
      .pipe(takeUntilDestroyed(destroyRef))
      .subscribe(() => this.refreshActivity$.next(true));
  }

  protected clientName(id: number): string {
    return this.pending().data?.names.get(id) ?? `Client #${id}`;
  }

  protected wait(iso: string): string {
    return waitText(iso, new Date());
  }

  protected rowAria(r: CreditRequest): string {
    return `${r.reference}, ${this.clientName(r.clientId)}, ${this.money(r.amount, 0)} MAD sur ${r.durationMonths} mois, ${this.channelLabels[r.channel]}, ${this.wait(r.submittedAt)}`;
  }

  protected describe(p: TimelinePoint): string {
    if (!p.count) return 'aucune opération';
    return `${p.count} opération${p.count > 1 ? 's' : ''}, débits ${this.money(p.debitTotal)} MAD, crédits ${this.money(p.creditTotal)} MAD`;
  }

  protected time(value: string | Date | null): string {
    if (!value) return '';
    return new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit', second: '2-digit' }).format(new Date(value));
  }

  protected refreshNow(): void {
    this.refreshActivity$.next(true);
  }

  protected retryPending(): void {
    this.reloadPending$.next();
  }

  protected retryStats(): void {
    this.reloadStats$.next();
  }

  protected retryActivity(): void {
    this.refreshActivity$.next(false);
  }
}

/** « Depuis 3 jours », « Depuis 5 h », « Depuis 12 min ». */
export function waitText(iso: string, now: Date): string {
  const minutes = Math.max(0, Math.floor((now.getTime() - new Date(iso).getTime()) / 60_000));
  if (minutes < 1) return 'À l’instant';
  if (minutes < 60) return `Depuis ${minutes} min`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `Depuis ${hours} h`;
  const days = Math.floor(hours / 24);
  return `Depuis ${days} jour${days > 1 ? 's' : ''}`;
}

/** Bornes ISO (yyyy-MM-dd, incluses) des puces de periode ; null = pas de borne. */
export function periodBounds(period: Period, now: Date): { from: string | null; to: string | null } {
  const day = (d: Date) =>
    `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
  const minus = (days: number) => new Date(now.getFullYear(), now.getMonth(), now.getDate() - days);
  switch (period) {
    case '7D':
      return { from: day(minus(6)), to: day(now) };
    case '30D':
      return { from: day(minus(29)), to: day(now) };
    case 'YEAR':
      return { from: `${now.getFullYear()}-01-01`, to: day(now) };
    case 'ALL':
      return { from: null, to: null };
  }
}

function hhmm(iso: string): string {
  return new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' }).format(new Date(iso));
}

function capitalize(text: string): string {
  return text.charAt(0).toUpperCase() + text.slice(1);
}
