import { Component, computed, inject, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, debounceTime, distinctUntilChanged, map, of, startWith, switchMap } from 'rxjs';
import { CreditRules, CreditSimulation, formatDuration } from '../../core/models/credit.model';
import { LoadState } from '../../core/models/state.model';
import { CreditService } from '../../core/services/credit.service';
import { formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';

interface SimulationState {
  status: 'IDLE' | 'LOADING' | 'LOADED' | 'ERROR';
  data: CreditSimulation | null;
  errorMessage: string | null;
}

/**
 * Simulateur de credit (role CLIENT) : montant et duree, mensualite et cout total calcules par credit-service
 * (GET /api/credits/simulation, memes regles que le depot). « Déposer cette demande » ouvre le depot existant
 * pre-rempli : le client verifie puis confirme, rien n'est enregistre avant.
 */
@Component({
  selector: 'app-credit-simulator',
  imports: [RouterLink, Skeleton, ErrorAlert],
  templateUrl: './credit-simulator.html',
})
export class CreditSimulator {
  private readonly credits = inject(CreditService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  protected readonly rulesState = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.credits.getRules().pipe(
          map((data): LoadState<CreditRules> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of<LoadState<CreditRules>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) })),
          startWith<LoadState<CreditRules>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  protected readonly amountText = signal('150000');
  protected readonly durationText = signal('84');

  protected readonly amount = computed(() => toNumber(this.amountText()));
  protected readonly duration = computed(() => toNumber(this.durationText()));

  protected readonly amountError = computed(() => {
    const rules = this.rulesState().data;
    const text = this.amountText().trim();
    const value = this.amount();
    if (!text) return 'Indiquez le montant souhaité.';
    if (value === null) return 'Le montant doit être un nombre.';
    if (value <= 0) return 'Le montant doit être strictement positif.';
    if (!/^\d+([.,]\d{1,2})?$/.test(text.replace(/\s/g, ''))) return 'Au plus 2 décimales.';
    if (rules && value > rules.amountMax) return `Le montant ne peut pas dépasser ${formatMoney(rules.amountMax)}.`;
    return null;
  });

  protected readonly durationError = computed(() => {
    const rules = this.rulesState().data;
    const value = this.duration();
    if (!this.durationText().trim()) return 'Indiquez la durée en mois.';
    if (value === null || !Number.isInteger(value)) return 'La durée doit être un nombre entier de mois.';
    if (rules && (value < rules.durationMin || value > rules.durationMax)) {
      return `La durée doit être comprise entre ${rules.durationMin} et ${rules.durationMax} mois.`;
    }
    return null;
  });

  /** Saisie valide a simuler (null sinon) ; le serveur recalcule et revalide. */
  private readonly input = computed(() =>
    this.rulesState().status === 'LOADED' && !this.amountError() && !this.durationError()
      ? { amount: this.amount()!, durationMonths: this.duration()! }
      : null,
  );

  protected readonly simulation = toSignal(
    toObservable(this.input).pipe(
      debounceTime(300),
      distinctUntilChanged((a, b) => a?.amount === b?.amount && a?.durationMonths === b?.durationMonths),
      switchMap((input) =>
        input === null
          ? of<SimulationState>({ status: 'IDLE', data: null, errorMessage: null })
          : this.credits.simulate(input.amount, input.durationMonths).pipe(
              map((data): SimulationState => ({ status: 'LOADED', data, errorMessage: null })),
              catchError((err) => of<SimulationState>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) })),
              startWith<SimulationState>({ status: 'LOADING', data: null, errorMessage: null }),
            ),
      ),
    ),
    { initialValue: { status: 'IDLE', data: null, errorMessage: null } as SimulationState },
  );

  /** Part des interets dans le total rembourse (barre de repartition). */
  protected readonly costShare = computed(() => {
    const s = this.simulation().data;
    return s && s.totalRepaid > 0 ? Math.round((s.totalCost / s.totalRepaid) * 1000) / 10 : 0;
  });

  protected readonly formatMoney = formatMoney;
  protected readonly formatDuration = formatDuration;

  protected setDurationYears(years: number): void {
    this.durationText.set(String(years * 12));
  }

  protected retryRules(): void {
    this.reload$.next();
  }
}

function toNumber(text: string): number | null {
  const normalized = text.trim().replace(/\s/g, '').replace(',', '.');
  if (!normalized) return null;
  const value = Number(normalized);
  return Number.isFinite(value) ? value : null;
}
