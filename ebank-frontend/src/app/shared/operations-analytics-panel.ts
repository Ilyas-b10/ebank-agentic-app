import { DatePipe } from '@angular/common';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import {
  BehaviorSubject,
  catchError,
  combineLatest,
  debounceTime,
  filter,
  interval,
  map,
  merge,
  of,
  startWith,
  switchMap,
} from 'rxjs';
import {
  AnalyticsSummary,
  CATEGORY_LABELS,
  CategoryTotals,
  LIVE_CATEGORY_LABELS,
  LiveOperation,
  OperationCategory,
} from '../core/models/analytics.model';
import { LoadState } from '../core/models/state.model';
import { AnalyticsService } from '../core/services/analytics.service';
import { formatMoney } from '../core/utils/format';
import { toErrorMessage } from '../core/utils/http-error';
import { ErrorAlert } from './error-alert';
import { OperationsChart } from './operations-chart';
import { Skeleton } from './skeleton';

type Preset = '1H' | '24H' | '7D';

const PRESET_MS: Record<Preset, number> = { '1H': 3_600_000, '24H': 86_400_000, '7D': 7 * 86_400_000 };

const CATEGORY_ICONS: Record<OperationCategory, { icon: string; tone: string }> = {
  DEPOSIT: { icon: 'bi-box-arrow-in-down', tone: 'emerald' },
  WITHDRAWAL: { icon: 'bi-box-arrow-up', tone: 'rose' },
  TRANSFER: { icon: 'bi-arrow-left-right', tone: 'navy' },
};

/**
 * Activite des comptes en temps reel (analytics-service, Kafka Streams). Le panneau se met a jour a chaque
 * operation recue par SSE ; si le flux est coupe, il se rafraichit toutes les 15 s en attendant la reconnexion.
 */
@Component({
  selector: 'app-operations-analytics-panel',
  imports: [DatePipe, RouterLink, Skeleton, ErrorAlert, OperationsChart],
  template: `
    <section class="mb-4" aria-labelledby="ops-analytics-title">
      <div class="d-flex flex-wrap align-items-center gap-2 mb-3 fade-up" style="--i: 1">
        <div class="me-auto">
          <h2 id="ops-analytics-title" class="h5 fw-bold mb-0">
            <i class="bi bi-activity text-primary me-2"></i>Activité des comptes
            <span class="live-badge ms-2" [class]="'live-' + live()" data-testid="live-status">
              <span class="live-dot"></span>{{ liveLabel() }}
            </span>
          </h2>
          <span class="small text-body-secondary">Dépôts, retraits et virements · Kafka Streams, fenêtres de 1 minute</span>
        </div>
        <div class="btn-group filter-pills" role="group" aria-label="Période de l'activité">
          @for (p of presets; track p.id) {
            <button type="button" class="btn btn-sm" [class.active]="preset() === p.id" (click)="preset.set(p.id)">{{ p.label }}</button>
          }
        </div>
      </div>

      @if (lastOperation(); as op) {
        <div class="live-ticker fade-up mb-3" data-testid="last-operation" [attr.data-event]="op.eventId">
          <i class="bi bi-lightning-charge-fill me-2"></i>
          <span class="fw-semibold">{{ liveLabels[op.category] }} {{ op.type === 'DEBIT' ? '(débit)' : '(crédit)' }}</span>
          de <span class="fw-semibold">{{ money(op.amount) }}</span>
          sur le compte <a [routerLink]="['/accounts', op.accountId]" class="font-monospace">{{ shortId(op.accountId) }}</a>
          <span class="text-body-secondary ms-1">· {{ op.operationDate | date: 'HH:mm:ss' }}</span>
        </div>
      }

      @switch (state().status) {
        @case ('LOADING') {
          <app-skeleton variant="stats" [count]="4" />
        }
        @case ('ERROR') {
          <app-error-alert title="Impossible de charger l'activité des comptes" [message]="state().errorMessage" (retry)="refresh$.next(false)" />
        }
        @case ('LOADED') {
          @if (state().data; as s) {
            <div class="row g-3 g-lg-4">
              <div class="col-6 col-xl-3">
                <div class="card stat-card h-100 fade-up" style="--i: 2">
                  <div class="card-body p-4">
                    <div class="d-flex align-items-center justify-content-between mb-3">
                      <span class="text-body-secondary fw-semibold small text-uppercase ls-wide">Opérations</span>
                      <span class="stat-icon tone-violet"><i class="bi bi-arrow-repeat"></i></span>
                    </div>
                    <div class="stat-value" data-testid="ops-count">{{ s.totals.count }}</div>
                    <div class="small text-body-secondary mt-1">sur {{ s.activeAccounts }} compte(s) actif(s)</div>
                  </div>
                </div>
              </div>
              <div class="col-6 col-xl-3">
                <div class="card stat-card h-100 fade-up" style="--i: 3">
                  <div class="card-body p-4">
                    <div class="d-flex align-items-center justify-content-between mb-3">
                      <span class="text-body-secondary fw-semibold small text-uppercase ls-wide">Crédits</span>
                      <span class="stat-icon tone-emerald"><i class="bi bi-graph-up-arrow"></i></span>
                    </div>
                    <div class="stat-value" data-testid="ops-credit">{{ money(s.totals.credit.total) }}</div>
                    <div class="small text-body-secondary mt-1">{{ s.totals.credit.count }} opération(s)</div>
                  </div>
                </div>
              </div>
              <div class="col-6 col-xl-3">
                <div class="card stat-card h-100 fade-up" style="--i: 4">
                  <div class="card-body p-4">
                    <div class="d-flex align-items-center justify-content-between mb-3">
                      <span class="text-body-secondary fw-semibold small text-uppercase ls-wide">Débits</span>
                      <span class="stat-icon tone-rose"><i class="bi bi-graph-down-arrow"></i></span>
                    </div>
                    <div class="stat-value" data-testid="ops-debit">{{ money(s.totals.debit.total) }}</div>
                    <div class="small text-body-secondary mt-1">{{ s.totals.debit.count }} opération(s)</div>
                  </div>
                </div>
              </div>
              <div class="col-6 col-xl-3">
                <div class="card stat-card h-100 fade-up" style="--i: 5">
                  <div class="card-body p-4">
                    <div class="d-flex align-items-center justify-content-between mb-3">
                      <span class="text-body-secondary fw-semibold small text-uppercase ls-wide">Flux net</span>
                      <span class="stat-icon tone-amber"><i class="bi bi-plus-slash-minus"></i></span>
                    </div>
                    <div class="stat-value" [class.text-danger]="s.net < 0" data-testid="ops-net">{{ money(s.net) }}</div>
                    <div class="small text-body-secondary mt-1">crédits − débits</div>
                  </div>
                </div>
              </div>
            </div>

            <div class="row g-3 g-lg-4 mt-1">
              <div class="col-lg-8">
                <div class="card h-100 fade-up" style="--i: 6">
                  <div class="card-body p-4">
                    <div class="d-flex align-items-center justify-content-between mb-3">
                      <div>
                        <h3 class="h6 fw-bold mb-0">Débits et crédits</h3>
                        <span class="small text-body-secondary">{{ bucketLabel(s.bucket) }} · {{ s.from | date: 'dd/MM HH:mm' }} → {{ s.to | date: 'dd/MM HH:mm' }}</span>
                      </div>
                    </div>
                    @if (s.totals.count) {
                      <app-operations-chart [points]="s.timeline" [bucket]="s.bucket" />
                    } @else {
                      <p class="text-body-secondary text-center py-5 mb-0" data-testid="ops-empty">
                        Aucune opération sur la période. Effectuez un dépôt, un retrait ou un virement : il apparaîtra ici en direct.
                      </p>
                    }
                  </div>
                </div>
              </div>
              <div class="col-lg-4">
                <div class="card h-100 fade-up" style="--i: 7">
                  <div class="card-body p-4">
                    <h3 class="h6 fw-bold mb-3">Par type d'opération</h3>
                    <ul class="list-unstyled mb-4 category-list">
                      @for (c of s.categories; track c.category) {
                        <li data-testid="ops-category" [attr.data-category]="c.category">
                          <div class="d-flex align-items-center gap-2 mb-1">
                            <span class="stat-icon stat-icon-sm" [class]="'tone-' + icons[c.category].tone"><i class="bi" [class]="icons[c.category].icon"></i></span>
                            <span class="fw-semibold flex-grow-1">{{ labels[c.category] }}</span>
                            <span class="small text-body-secondary text-nowrap">{{ c.count }} · {{ money(c.total) }}</span>
                          </div>
                          <div class="progress" role="progressbar" [attr.aria-label]="labels[c.category]" style="height: 6px">
                            <div class="progress-bar" [class]="'bg-tone-' + icons[c.category].tone" [style.width.%]="share(c, s.categories)"></div>
                          </div>
                        </li>
                      }
                    </ul>
                    <h3 class="h6 fw-bold mb-2">Comptes les plus actifs</h3>
                    <ul class="list-unstyled mb-0 small">
                      @for (a of s.topAccounts; track a.accountId) {
                        <li class="d-flex align-items-center gap-2 py-1 border-bottom border-light-subtle">
                          <a [routerLink]="['/accounts', a.accountId]" class="font-monospace me-auto text-truncate">{{ shortId(a.accountId) }}</a>
                          <span class="text-nowrap">{{ a.count }} op.</span>
                          @if (a.creditTotal) { <span class="text-success text-nowrap">+{{ money(a.creditTotal) }}</span> }
                          @if (a.debitTotal) { <span class="text-danger text-nowrap">−{{ money(a.debitTotal) }}</span> }
                        </li>
                      } @empty {
                        <li class="text-body-secondary">Aucun compte actif sur la période.</li>
                      }
                    </ul>
                  </div>
                </div>
              </div>
            </div>
          }
        }
      }
    </section>
  `,
})
export class OperationsAnalyticsPanel {
  private readonly analytics = inject(AnalyticsService);

  protected readonly presets: { id: Preset; label: string }[] = [
    { id: '1H', label: '1 heure' },
    { id: '24H', label: '24 heures' },
    { id: '7D', label: '7 jours' },
  ];
  protected readonly preset = signal<Preset>('1H');
  protected readonly labels = CATEGORY_LABELS;
  protected readonly liveLabels = LIVE_CATEGORY_LABELS;
  protected readonly icons = CATEGORY_ICONS;
  protected readonly lastOperation = signal<LiveOperation | null>(null);
  protected readonly live = this.analytics.liveStatus;
  protected readonly liveLabel = computed(() =>
    ({ live: 'En direct', connecting: 'Connexion…', offline: 'Hors ligne' })[this.live()],
  );

  /** true = rafraichissement silencieux (garde les chiffres affiches pendant le chargement). */
  protected readonly refresh$ = new BehaviorSubject<boolean>(false);

  protected readonly state = toSignal(
    combineLatest([toObservable(this.preset), this.refresh$]).pipe(
      switchMap(([preset, silent]) => {
        const to = new Date();
        const from = new Date(to.getTime() - PRESET_MS[preset]);
        const load$ = this.analytics.getSummary(from, to, silent).pipe(
          map((data): LoadState<AnalyticsSummary> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) =>
            of<LoadState<AnalyticsSummary>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) }),
          ),
        );
        return silent
          ? load$.pipe(filter((s) => s.status === 'LOADED'))
          : load$.pipe(startWith<LoadState<AnalyticsSummary>>({ status: 'LOADING', data: null, errorMessage: null }));
      }),
    ),
    { initialValue: { status: 'LOADING', data: null, errorMessage: null } as LoadState<AnalyticsSummary> },
  );

  constructor() {
    const destroyRef = inject(DestroyRef);
    const operations$ = this.analytics.operations$.pipe(takeUntilDestroyed(destroyRef));
    operations$.subscribe((op) => this.lastOperation.set(op));
    // une rafale d'operations (virement = 2 evenements) ne declenche qu'un rechargement
    const onOperation$ = operations$.pipe(debounceTime(400));
    const whileOffline$ = toObservable(this.live).pipe(
      switchMap((status) => (status === 'offline' ? interval(15_000) : of())),
    );
    merge(onOperation$, whileOffline$)
      .pipe(takeUntilDestroyed(destroyRef))
      .subscribe(() => this.refresh$.next(true));
  }

  protected money(value: number): string {
    return formatMoney(value);
  }

  protected shortId(id: string): string {
    return id.length > 13 ? `${id.slice(0, 8)}…${id.slice(-4)}` : id;
  }

  protected share(c: CategoryTotals, all: CategoryTotals[]): number {
    const total = all.reduce((sum, x) => sum + x.total, 0);
    return total ? Math.round((c.total / total) * 100) : 0;
  }

  protected bucketLabel(bucket: string): string {
    return bucket === 'PT24H' ? 'Par jour' : bucket === 'PT1H' ? 'Par heure' : 'Par minute';
  }
}
