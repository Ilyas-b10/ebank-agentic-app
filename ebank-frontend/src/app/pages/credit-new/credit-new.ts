import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, OnInit, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, startWith, switchMap } from 'rxjs';
import { CreditRequest, CreditRules, formatDuration } from '../../core/models/credit.model';
import { LoadState } from '../../core/models/state.model';
import { CreditService } from '../../core/services/credit.service';
import { formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';

type Step = 'FORM' | 'CONFIRM' | 'DONE';

/**
 * Depot d'une demande en 3 etapes : saisie, recapitulatif a confirmer, reference.
 * Rien n'est envoye avant la confirmation. Le corps ne contient que le montant et la duree :
 * le client est identifie par le serveur a partir du jeton. Le serveur revalide tout.
 */
@Component({
  selector: 'app-credit-new',
  imports: [RouterLink, Skeleton, ErrorAlert],
  templateUrl: './credit-new.html',
})
export class CreditNew implements OnInit {
  private readonly credits = inject(CreditService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  protected readonly rulesState = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.credits.getRules().pipe(
          map((data): LoadState<CreditRules> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) =>
            of<LoadState<CreditRules>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) }),
          ),
          startWith<LoadState<CreditRules>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  /** Pre-remplissage depuis le simulateur (?montant=&duree=) : le client verifie et confirme comme d'habitude. */
  readonly montant = input<string | undefined>();
  readonly duree = input<string | undefined>();
  protected readonly fromSimulation = signal(false);

  protected readonly step = signal<Step>('FORM');
  protected readonly amountText = signal('');
  protected readonly durationText = signal('');
  /** Les erreurs ne s'affichent qu'apres une premiere tentative ou une saisie. */
  protected readonly touched = signal(false);
  protected readonly submitting = signal(false);
  protected readonly serverError = signal<string | null>(null);
  protected readonly created = signal<CreditRequest | null>(null);

  protected readonly amount = computed(() => toNumber(this.amountText()));
  protected readonly duration = computed(() => toNumber(this.durationText()));

  protected readonly amountError = computed(() => {
    const rules = this.rulesState().data;
    const text = this.amountText().trim();
    const value = this.amount();
    if (!text) return 'Indiquez le montant souhaité.';
    if (value === null) return 'Le montant doit être un nombre.';
    if (value <= 0) return 'Le montant doit être strictement positif.';
    if (!/^\d+([.,]\d{1,2})?$/.test(text)) return 'Au plus 2 décimales.';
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

  protected readonly valid = computed(() => !this.amountError() && !this.durationError());

  protected readonly formatMoney = formatMoney;
  protected readonly formatDuration = formatDuration;

  ngOnInit(): void {
    const amount = this.montant()?.trim();
    const duration = this.duree()?.trim();
    if (amount && duration) {
      this.amountText.set(amount);
      this.durationText.set(duration);
      this.fromSimulation.set(true);
    }
  }

  protected review(): void {
    this.touched.set(true);
    this.serverError.set(null);
    if (this.valid()) this.step.set('CONFIRM');
  }

  protected edit(): void {
    this.step.set('FORM');
  }

  protected confirm(): void {
    if (this.submitting() || !this.valid()) return;
    this.submitting.set(true);
    this.serverError.set(null);
    this.credits.submit({ amount: this.amount()!, durationMonths: this.duration()! }).subscribe({
      next: (created) => {
        this.created.set(created);
        this.submitting.set(false);
        this.step.set('DONE');
      },
      error: (err) => {
        this.submitting.set(false);
        this.serverError.set(toErrorMessage(err));
        // Saisie refusee par le serveur : retour au formulaire pour la corriger.
        if (err instanceof HttpErrorResponse && err.status === 400) this.step.set('FORM');
      },
    });
  }

  protected restart(): void {
    this.amountText.set('');
    this.durationText.set('');
    this.touched.set(false);
    this.serverError.set(null);
    this.created.set(null);
    this.step.set('FORM');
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
