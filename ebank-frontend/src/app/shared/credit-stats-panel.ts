import { Component, computed, inject, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, combineLatest, map, of, startWith, switchMap } from 'rxjs';
import { CreditStats } from '../core/models/credit.model';
import { LoadState } from '../core/models/state.model';
import { CreditService } from '../core/services/credit.service';
import { toErrorMessage } from '../core/utils/http-error';
import { ErrorAlert } from './error-alert';
import { Skeleton } from './skeleton';

type Preset = '7D' | '30D' | 'YEAR' | 'ALL' | 'CUSTOM';

/**
 * Tableau de bord conseiller : les 4 indicateurs des demandes de credit (en attente, acceptees, refusees,
 * delai moyen de decision) sur une periode de depot. Les deux canaux (web et Telegram) sont comptes ensemble.
 */
@Component({
  selector: 'app-credit-stats-panel',
  imports: [RouterLink, Skeleton, ErrorAlert],
  template: `
    <section class="mb-4" aria-labelledby="credit-stats-title">
      <div class="d-flex flex-wrap align-items-center gap-2 mb-3 fade-up" style="--i: 1">
        <div class="me-auto">
          <h2 id="credit-stats-title" class="h5 fw-bold mb-0"><i class="bi bi-cash-coin text-primary me-2"></i>Demandes de crédit</h2>
          <span class="small text-body-secondary">Web et Telegram · demandes déposées {{ periodLabel() }}</span>
        </div>
        <div class="btn-group filter-pills flex-wrap" role="group" aria-label="Période">
          @for (p of presets; track p.id) {
            <button type="button" class="btn btn-sm" [class.active]="preset() === p.id" (click)="preset.set(p.id)">{{ p.label }}</button>
          }
        </div>
      </div>
      @if (preset() === 'CUSTOM') {
        <div class="d-flex flex-wrap gap-2 align-items-center mb-3 fade-up">
          <label for="stats-from" class="small fw-semibold">Du</label>
          <input id="stats-from" type="date" class="form-control form-control-sm w-auto" [value]="customFrom()"
                 (change)="customFrom.set($any($event.target).value)" [class.is-invalid]="customError()" />
          <label for="stats-to" class="small fw-semibold">au</label>
          <input id="stats-to" type="date" class="form-control form-control-sm w-auto" [value]="customTo()"
                 (change)="customTo.set($any($event.target).value)" [class.is-invalid]="customError()" />
          @if (customError()) { <span class="text-danger small">{{ customError() }}</span> }
        </div>
      }

      @switch (state().status) {
        @case ('LOADING') {
          <app-skeleton variant="stats" [count]="4" />
        }
        @case ('ERROR') {
          <app-error-alert title="Impossible de charger les indicateurs de crédit" [message]="state().errorMessage" (retry)="reload$.next()" />
        }
        @case ('LOADED') {
          @if (state().data; as s) {
            <div class="row g-3 g-lg-4">
              <div class="col-6 col-xl-3">
                <a routerLink="/credits" [queryParams]="{ status: 'EN_ATTENTE' }" class="card stat-card card-hover h-100 fade-up text-decoration-none" style="--i: 2">
                  <div class="card-body p-4">
                    <div class="d-flex align-items-center justify-content-between mb-3">
                      <span class="text-body-secondary fw-semibold small text-uppercase ls-wide">En attente</span>
                      <span class="stat-icon tone-amber"><i class="bi bi-hourglass-split"></i></span>
                    </div>
                    <div class="stat-value text-body" data-testid="stat-pending">{{ s.pending }}</div>
                    <div class="small text-body-secondary mt-1">à traiter <i class="bi bi-arrow-right"></i></div>
                  </div>
                </a>
              </div>
              <div class="col-6 col-xl-3">
                <div class="card stat-card card-hover h-100 fade-up" style="--i: 3">
                  <div class="card-body p-4">
                    <div class="d-flex align-items-center justify-content-between mb-3">
                      <span class="text-body-secondary fw-semibold small text-uppercase ls-wide">Acceptées</span>
                      <span class="stat-icon tone-emerald"><i class="bi bi-check-circle-fill"></i></span>
                    </div>
                    <div class="stat-value" data-testid="stat-accepted">{{ s.accepted }}</div>
                    <div class="small text-body-secondary mt-1">{{ share(s.accepted, s.total) }} des demandes</div>
                  </div>
                </div>
              </div>
              <div class="col-6 col-xl-3">
                <div class="card stat-card card-hover h-100 fade-up" style="--i: 4">
                  <div class="card-body p-4">
                    <div class="d-flex align-items-center justify-content-between mb-3">
                      <span class="text-body-secondary fw-semibold small text-uppercase ls-wide">Refusées</span>
                      <span class="stat-icon tone-rose"><i class="bi bi-x-circle-fill"></i></span>
                    </div>
                    <div class="stat-value" data-testid="stat-refused">{{ s.refused }}</div>
                    <div class="small text-body-secondary mt-1">{{ share(s.refused, s.total) }} des demandes</div>
                  </div>
                </div>
              </div>
              <div class="col-6 col-xl-3">
                <div class="card stat-card card-hover h-100 fade-up" style="--i: 5">
                  <div class="card-body p-4">
                    <div class="d-flex align-items-center justify-content-between mb-3">
                      <span class="text-body-secondary fw-semibold small text-uppercase ls-wide">Délai moyen</span>
                      <span class="stat-icon tone-violet"><i class="bi bi-stopwatch"></i></span>
                    </div>
                    <div class="stat-value" data-testid="stat-delay">{{ s.averageDecisionDelay ?? '—' }}</div>
                    <div class="small text-body-secondary mt-1">
                      @if (s.decidedCount) { dépôt → décision, sur {{ s.decidedCount }} traitée(s) } @else { aucune demande traitée }
                    </div>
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
export class CreditStatsPanel {
  private readonly credits = inject(CreditService);
  protected readonly reload$ = new BehaviorSubject<void>(undefined);

  protected readonly presets: { id: Preset; label: string }[] = [
    { id: '7D', label: '7 jours' },
    { id: '30D', label: '30 jours' },
    { id: 'YEAR', label: 'Cette année' },
    { id: 'ALL', label: 'Tout' },
    { id: 'CUSTOM', label: 'Personnalisée' },
  ];
  protected readonly preset = signal<Preset>('ALL');
  protected readonly customFrom = signal('');
  protected readonly customTo = signal('');

  protected readonly customError = computed(() =>
    this.customFrom() && this.customTo() && this.customFrom() > this.customTo()
      ? 'La date de début doit précéder la date de fin.'
      : null,
  );

  /** Bornes ISO (yyyy-MM-dd), incluses ; null = pas de borne. Undefined si la periode saisie est invalide. */
  private readonly period = computed<{ from: string | null; to: string | null } | undefined>(() => {
    const today = new Date();
    switch (this.preset()) {
      case '7D':
        return { from: isoDate(addDays(today, -6)), to: isoDate(today) };
      case '30D':
        return { from: isoDate(addDays(today, -29)), to: isoDate(today) };
      case 'YEAR':
        return { from: `${today.getFullYear()}-01-01`, to: isoDate(today) };
      case 'ALL':
        return { from: null, to: null };
      case 'CUSTOM':
        return this.customError() ? undefined : { from: this.customFrom() || null, to: this.customTo() || null };
    }
  });

  protected readonly periodLabel = computed(() => {
    const p = this.period();
    if (!p || (!p.from && !p.to)) return 'depuis le début';
    const fmt = (d: string) => d.split('-').reverse().join('/');
    if (p.from && p.to) return `du ${fmt(p.from)} au ${fmt(p.to)}`;
    return p.from ? `depuis le ${fmt(p.from)}` : `jusqu'au ${fmt(p.to!)}`;
  });

  protected readonly state = toSignal(
    combineLatest([toObservable(this.period), this.reload$]).pipe(
      switchMap(([p]) =>
        p === undefined
          ? of<LoadState<CreditStats>>({ status: 'LOADING', data: null, errorMessage: null })
          : this.credits.getStats(p.from, p.to).pipe(
              map((data): LoadState<CreditStats> => ({ status: 'LOADED', data, errorMessage: null })),
              catchError((err) =>
                of<LoadState<CreditStats>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) }),
              ),
              startWith<LoadState<CreditStats>>({ status: 'LOADING', data: null, errorMessage: null }),
            ),
      ),
    ),
    { initialValue: { status: 'LOADING', data: null, errorMessage: null } as LoadState<CreditStats> },
  );

  protected share(part: number, total: number): string {
    return total ? `${Math.round((part / total) * 100)} %` : '0 %';
  }
}

function addDays(date: Date, days: number): Date {
  const d = new Date(date);
  d.setDate(d.getDate() + days);
  return d;
}

/** Date locale (et non UTC) au format yyyy-MM-dd. */
function isoDate(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}
