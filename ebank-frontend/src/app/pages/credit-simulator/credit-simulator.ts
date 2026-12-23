import { Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, debounceTime, distinctUntilChanged, forkJoin, map, Observable, of, startWith, switchMap } from 'rxjs';
import { CreditRules, CreditSimulation } from '../../core/models/credit.model';
import { LoadState } from '../../core/models/state.model';
import { CreditService } from '../../core/services/credit.service';
import { decimalCount, formatAmount, formatSigned, parseAmount } from '../../core/utils/amount';
import { isServiceUnavailable, toErrorMessage } from '../../core/utils/http-error';
import { EbIcon } from '../../ui/icon';
import { EbStateMessage } from '../../ui/state-message';

interface Simulations {
  current: CreditSimulation;
  shorter: CreditSimulation | null;
  longer: CreditSimulation | null;
}

interface SimulationState {
  status: 'IDLE' | 'LOADING' | 'LOADED' | 'ERROR';
  data: Simulations | null;
  errorMessage: string | null;
}

/** Durees rapides de la maquette (en mois), gardees si elles respectent les regles du serveur. */
const QUICK_MONTHS = [12, 36, 60, 120, 240];
const AMOUNT_MIN = 1000;

/**
 * Simulateur de credit (role CLIENT, maquette Simulateur) : la mensualite domine, avec le cout des interets et
 * la comparaison avec une duree plus courte et plus longue. Tous les chiffres viennent de credit-service
 * (GET /api/credits/simulation, memes regles que le depot). « Demander ce crédit » ouvre le depot existant
 * pre-rempli : rien n'est enregistre avant la confirmation du client.
 */
@Component({
  selector: 'app-credit-simulator',
  imports: [RouterLink, EbIcon, EbStateMessage],
  templateUrl: './credit-simulator.html',
  styleUrl: './credit-simulator.scss',
})
export class CreditSimulator {
  private readonly credits = inject(CreditService);
  private readonly router = inject(Router);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  protected readonly rulesState = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.credits.getRules().pipe(
          map((data): LoadState<CreditRules> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) =>
            of<LoadState<CreditRules>>({
              status: 'ERROR',
              data: null,
              errorMessage: toErrorMessage(err),
              unavailable: isServiceUnavailable(err),
            }),
          ),
          startWith<LoadState<CreditRules>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  protected readonly amountText = signal('150000');
  protected readonly durationText = signal('60');

  protected readonly amount = computed(() => parseAmount(this.amountText()));
  protected readonly duration = computed(() => parseAmount(this.durationText()));

  protected readonly amountError = computed(() => {
    const rules = this.rulesState().data;
    const value = this.amount();
    if (!this.amountText().trim()) return 'Indiquez le montant souhaité.';
    if (value === null) return 'Le montant doit être un nombre.';
    if (value <= 0) return 'Le montant doit être supérieur à 0.';
    if (decimalCount(this.amountText()) > 2) return 'Deux décimales au maximum.';
    if (rules && value > rules.amountMax) return `Le montant ne peut pas dépasser ${formatAmount(rules.amountMax, 0)} MAD.`;
    return null;
  });

  protected readonly durationError = computed(() => {
    const rules = this.rulesState().data;
    const value = this.duration();
    if (!this.durationText().trim()) return 'Indiquez la durée en mois.';
    if (value === null || !Number.isInteger(value)) return 'La durée doit être un nombre entier de mois.';
    if (rules && (value < rules.durationMin || value > rules.durationMax)) {
      return `Entre ${rules.durationMin} et ${rules.durationMax} mois.`;
    }
    return null;
  });

  protected readonly hasError = computed(() => !!this.amountError() || !!this.durationError());

  protected readonly quickDurations = computed(() => {
    const rules = this.rulesState().data;
    return rules ? QUICK_MONTHS.filter((m) => m >= rules.durationMin && m <= rules.durationMax) : [];
  });

  /** Duree voisine plus courte et plus longue (durees rapides, puis bornes des regles). */
  private readonly neighbours = computed(() => {
    const rules = this.rulesState().data;
    const n = this.duration();
    if (!rules || n === null) return { shorter: null, longer: null };
    const quick = this.quickDurations();
    const shorter = quick.filter((q) => q < n).pop() ?? (n > rules.durationMin ? rules.durationMin : null);
    const longer = quick.find((q) => q > n) ?? (n < rules.durationMax ? rules.durationMax : null);
    return { shorter, longer };
  });

  /** Saisie valide a simuler (null sinon) ; le serveur recalcule et revalide. */
  private readonly input = computed(() =>
    this.rulesState().status === 'LOADED' && !this.hasError()
      ? { amount: this.amount()!, months: this.duration()!, ...this.neighbours() }
      : null,
  );

  protected readonly simulation = toSignal(
    toObservable(this.input).pipe(
      debounceTime(300),
      distinctUntilChanged((a, b) => a?.amount === b?.amount && a?.months === b?.months),
      switchMap((input) => {
        if (input === null) return of<SimulationState>({ status: 'IDLE', data: null, errorMessage: null });
        const optional = (months: number | null): Observable<CreditSimulation | null> =>
          months === null ? of(null) : this.credits.simulate(input.amount, months).pipe(catchError(() => of(null)));
        return forkJoin({
          current: this.credits.simulate(input.amount, input.months),
          shorter: optional(input.shorter),
          longer: optional(input.longer),
        }).pipe(
          map((data): SimulationState => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of<SimulationState>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) })),
          startWith<SimulationState>({ status: 'LOADING', data: null, errorMessage: null }),
        );
      }),
    ),
    { initialValue: { status: 'IDLE', data: null, errorMessage: null } as SimulationState },
  );

  /** Dernier resultat valide : reste affiche (grise) pendant une saisie incorrecte ou un recalcul. */
  protected readonly shown = linkedSignal<Simulations | null, Simulations | null>({
    source: () => this.simulation().data,
    computation: (data, previous) => data ?? previous?.value ?? null,
  });

  protected readonly stale = computed(() => this.hasError() || this.simulation().status === 'LOADING');

  /** Part des interets dans le montant emprunte (« 14,6 % »). */
  protected readonly interestShare = computed(() => {
    const s = this.shown()?.current;
    if (!s || !s.amount) return '';
    return (Math.round((s.totalCost / s.amount) * 1000) / 10).toLocaleString('fr-FR') + ' %';
  });

  /** Position (0 a 1000) du curseur de montant, sur une echelle logarithmique. */
  protected readonly amountPosition = computed(() => {
    const max = this.rulesState().data?.amountMax ?? 5_000_000;
    const value = Math.min(Math.max(this.amount() ?? AMOUNT_MIN, AMOUNT_MIN), max);
    return Math.round((Math.log(value / AMOUNT_MIN) / Math.log(max / AMOUNT_MIN)) * 1000);
  });

  protected readonly durationFill = computed(() => {
    const rules = this.rulesState().data;
    const n = this.duration();
    if (!rules || n === null || rules.durationMax === rules.durationMin) return 0;
    return Math.min(1, Math.max(0, (n - rules.durationMin) / (rules.durationMax - rules.durationMin)));
  });

  protected readonly amountMin = AMOUNT_MIN;
  protected readonly money = formatAmount;
  protected readonly signed = formatSigned;
  protected readonly words = durationWords;

  protected slideAmount(position: number): void {
    const max = this.rulesState().data?.amountMax ?? 5_000_000;
    const raw = AMOUNT_MIN * Math.pow(max / AMOUNT_MIN, position / 1000);
    const step = raw < 10_000 ? 100 : raw < 100_000 ? 1000 : 5000;
    this.amountText.set(String(Math.min(max, Math.max(AMOUNT_MIN, Math.round(raw / step) * step))));
  }

  protected setDuration(months: number): void {
    this.durationText.set(String(months));
  }

  protected ask(): void {
    const s = this.shown()?.current;
    if (!s || this.stale()) return;
    void this.router.navigate(['/mes-demandes/nouvelle'], { queryParams: { montant: s.amount, duree: s.durationMonths } });
  }

  protected retryRules(): void {
    this.reload$.next();
  }
}

/** « 5 ans », « 1 an et 6 mois », « 9 mois ». */
export function durationWords(months: number): string {
  const years = Math.floor(months / 12);
  const rest = months % 12;
  const y = years ? `${years} an${years > 1 ? 's' : ''}` : '';
  const m = rest ? `${rest} mois` : '';
  return [y, m].filter(Boolean).join(' et ') || '0 mois';
}
