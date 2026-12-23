import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, startWith, switchMap } from 'rxjs';
import { MyAccount, MyAccounts, OwnTransferResult, shortAccountId } from '../../core/models/my-account.model';
import { LoadState } from '../../core/models/state.model';
import { MyAccountsService } from '../../core/services/my-accounts.service';
import { ACCOUNT_TYPE_LABELS, formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';

type Step = 'FORM' | 'CONFIRM' | 'DONE';

const MAX_LABEL = 80;

/**
 * Virement entre ses propres comptes, en 3 etapes : saisie, recapitulatif a confirmer, resultat.
 * Rien n'est envoye avant la confirmation. Le serveur revalide tout : appartenance des deux comptes (404),
 * solde suffisant et montant (400).
 */
@Component({
  selector: 'app-my-transfer',
  imports: [RouterLink, Skeleton, ErrorAlert],
  templateUrl: './my-transfer.html',
})
export class MyTransfer {
  private readonly service = inject(MyAccountsService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  /** Compte a debiter propose par defaut (?depuis=ID). */
  readonly depuis = input<string | undefined>();

  protected readonly typeLabels = ACCOUNT_TYPE_LABELS;
  protected readonly formatMoney = formatMoney;
  protected readonly shortId = shortAccountId;
  protected readonly maxLabel = MAX_LABEL;

  protected readonly state = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.service.getMine().pipe(
          map((data): LoadState<MyAccounts> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of<LoadState<MyAccounts>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) })),
          startWith<LoadState<MyAccounts>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  protected readonly accounts = computed(() => this.state().data?.accounts ?? []);

  protected readonly step = signal<Step>('FORM');
  protected readonly sourceId = linkedSignal<string>(() => {
    const list = this.accounts();
    return list.find((a) => a.id === this.depuis())?.id ?? list[0]?.id ?? '';
  });
  protected readonly destinationId = linkedSignal<string>(() => {
    const source = this.sourceId();
    return this.accounts().find((a) => a.id !== source)?.id ?? '';
  });
  protected readonly amountText = signal('');
  protected readonly label = signal('');
  protected readonly touched = signal(false);
  protected readonly submitting = signal(false);
  protected readonly serverError = signal<string | null>(null);
  protected readonly result = signal<OwnTransferResult | null>(null);

  protected readonly source = computed(() => this.find(this.sourceId()));
  protected readonly destination = computed(() => this.find(this.destinationId()));
  protected readonly destinations = computed(() => this.accounts().filter((a) => a.id !== this.sourceId()));
  protected readonly amount = computed(() => toNumber(this.amountText()));

  protected readonly accountError = computed(() => {
    if (this.accounts().length < 2) return 'Il faut au moins deux comptes pour faire un virement entre vos comptes.';
    if (!this.source() || !this.destination()) return 'Choisissez le compte à débiter et le compte à créditer.';
    if (this.sourceId() === this.destinationId()) return 'Les deux comptes doivent être différents.';
    return null;
  });

  protected readonly amountError = computed(() => {
    const text = this.amountText().trim();
    const value = this.amount();
    const source = this.source();
    if (!text) return 'Indiquez le montant du virement.';
    if (value === null) return 'Le montant doit être un nombre.';
    if (value <= 0) return 'Le montant doit être strictement positif.';
    if (!/^\d+([.,]\d{1,2})?$/.test(text.replace(/\s/g, ''))) return 'Au plus 2 décimales.';
    if (source && value > source.balance) return `Solde insuffisant : ${formatMoney(source.balance, source.currency)} disponibles.`;
    return null;
  });

  protected readonly labelError = computed(() =>
    this.label().trim().length > MAX_LABEL ? `Le motif ne peut pas dépasser ${MAX_LABEL} caractères.` : null,
  );

  protected readonly valid = computed(() => !this.accountError() && !this.amountError() && !this.labelError());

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
    this.service
      .transfer({
        sourceAccountId: this.sourceId(),
        destinationAccountId: this.destinationId(),
        amount: this.amount()!,
        description: this.label().trim() || null,
      })
      .subscribe({
        next: (result) => {
          this.result.set(result);
          this.submitting.set(false);
          this.step.set('DONE');
        },
        error: (err) => {
          this.submitting.set(false);
          this.serverError.set(toErrorMessage(err));
          // Refus du serveur (solde, montant, compte) : retour au formulaire avec des soldes a jour.
          if (err instanceof HttpErrorResponse && (err.status === 400 || err.status === 404)) {
            this.step.set('FORM');
            this.reload$.next();
          }
        },
      });
  }

  protected restart(): void {
    this.amountText.set('');
    this.label.set('');
    this.touched.set(false);
    this.serverError.set(null);
    this.result.set(null);
    this.step.set('FORM');
    this.reload$.next();
  }

  protected retry(): void {
    this.reload$.next();
  }

  protected accountLabel(a: MyAccount): string {
    return `${this.typeLabels[a.type]} ${shortAccountId(a.id)} · ${formatMoney(a.balance, a.currency)}`;
  }

  private find(id: string): MyAccount | undefined {
    return this.accounts().find((a) => a.id === id);
  }
}

function toNumber(text: string): number | null {
  const normalized = text.trim().replace(/\s/g, '').replace(',', '.');
  if (!normalized) return null;
  const value = Number(normalized);
  return Number.isFinite(value) ? value : null;
}
