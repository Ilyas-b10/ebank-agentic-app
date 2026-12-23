import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, startWith, switchMap } from 'rxjs';
import { MyAccount, MyAccounts, OwnTransferResult, shortAccountId } from '../../core/models/my-account.model';
import { LoadState } from '../../core/models/state.model';
import { MyAccountsService } from '../../core/services/my-accounts.service';
import { decimalCount, formatAmount, formatSigned, parseAmount } from '../../core/utils/amount';
import { ACCOUNT_TYPE_LABELS } from '../../core/utils/format';
import { isServiceUnavailable, toErrorMessage } from '../../core/utils/http-error';
import { EbZellige } from '../../ui/brand';
import { EbIcon } from '../../ui/icon';
import { EbStateMessage } from '../../ui/state-message';

type Step = 'FORM' | 'CONFIRM' | 'DONE';

const MAX_LABEL = 80;

/**
 * Virement entre ses propres comptes (maquette Virement), en 3 etapes : saisie, verification, confirmation.
 * Les soldes « Après le virement » suivent la saisie ; rien n'est envoye avant la confirmation. Le serveur
 * revalide tout : appartenance des deux comptes (404), solde suffisant et montant (400).
 */
@Component({
  selector: 'app-my-transfer',
  imports: [RouterLink, EbIcon, EbZellige, EbStateMessage],
  templateUrl: './my-transfer.html',
  styleUrl: './my-transfer.scss',
})
export class MyTransfer {
  private readonly service = inject(MyAccountsService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  /** Compte a debiter propose par defaut (?depuis=ID). */
  readonly depuis = input<string | undefined>();

  protected readonly typeLabels = ACCOUNT_TYPE_LABELS;
  protected readonly shortId = shortAccountId;
  protected readonly money = formatAmount;
  protected readonly signed = formatSigned;
  protected readonly maxLabel = MAX_LABEL;
  protected readonly steps: { id: Step; label: string }[] = [
    { id: 'FORM', label: '1. Saisie' },
    { id: 'CONFIRM', label: '2. Vérification' },
    { id: 'DONE', label: '3. Confirmation' },
  ];

  protected readonly state = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.service.getMine().pipe(
          map((data): LoadState<MyAccounts> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) =>
            of<LoadState<MyAccounts>>({
              status: 'ERROR',
              data: null,
              errorMessage: toErrorMessage(err),
              unavailable: isServiceUnavailable(err),
            }),
          ),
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
  protected readonly submitting = signal(false);
  protected readonly serverError = signal<string | null>(null);
  protected readonly result = signal<OwnTransferResult | null>(null);
  protected readonly doneAt = signal<Date | null>(null);

  protected readonly source = computed(() => this.find(this.sourceId()));
  protected readonly destination = computed(() => this.find(this.destinationId()));
  protected readonly destinations = computed(() => this.accounts().filter((a) => a.id !== this.sourceId()));
  protected readonly amount = computed(() => parseAmount(this.amountText()));
  protected readonly currency = computed(() => this.source()?.currency ?? 'MAD');

  protected readonly accountError = computed(() => {
    if (this.accounts().length < 2) return 'Il faut au moins deux comptes pour faire un virement entre vos comptes.';
    if (!this.source() || !this.destination()) return 'Choisissez le compte à débiter et le compte à créditer.';
    if (this.sourceId() === this.destinationId()) return 'Les deux comptes doivent être différents.';
    return null;
  });

  /** Les trois erreurs de la maquette (montant ≤ 0, plus de deux décimales, solde insuffisant), plus la saisie non numerique. */
  protected readonly amountError = computed(() => {
    const text = this.amountText().trim();
    if (!text) return null;
    const value = this.amount();
    const source = this.source();
    if (value === null) return 'Saisissez un montant en chiffres, par exemple 2 000,50.';
    if (decimalCount(text) > 2) return 'Deux décimales au maximum.';
    if (value <= 0) return 'Le montant doit être supérieur à 0.';
    if (source && value > source.balance) {
      return `Solde insuffisant : ${formatAmount(source.balance)} ${source.currency} disponibles sur le ${this.typeLabels[source.type].toLowerCase()}.`;
    }
    return null;
  });

  protected readonly valid = computed(
    () => !this.accountError() && !!this.amountText().trim() && !this.amountError() && this.label().trim().length <= MAX_LABEL,
  );

  /** Montant pris en compte dans les soldes « Après le virement » (0 tant que la saisie est incomplete ou fausse). */
  protected readonly liveAmount = computed(() => (this.valid() ? this.amount()! : 0));

  /** Libelle que le serveur ecrira sur le compte debite (meme construction qu'ebank-service). */
  protected readonly debitLabel = computed(() => {
    const destination = this.destination();
    if (!destination) return '';
    const motif = this.label().trim();
    return `Virement vers ${this.typeLabels[destination.type].toLowerCase()} ${shortAccountId(destination.id)}${motif ? ' - ' + motif : ''}`;
  });

  /** Soldes apres le virement : estimes pendant la saisie, ceux renvoyes par le serveur une fois le virement fait. */
  protected readonly after = computed(() => {
    const source = this.source();
    const destination = this.destination();
    const result = this.result();
    if (!source || !destination) return [];
    if (result) {
      return [
        { account: source, balance: result.sourceBalance, note: `Débité de ${formatAmount(result.amount)} ${result.currency}` },
        { account: destination, balance: result.destinationBalance, note: `Crédité de ${formatAmount(result.amount)} ${result.currency}` },
      ];
    }
    const value = this.liveAmount();
    const note = (a: MyAccount, sign: 1 | -1) =>
      value ? `Aujourd’hui ${formatAmount(a.balance)} ${a.currency}, ${formatSigned(sign * value)}` : 'Solde actuel';
    return [
      { account: source, balance: source.balance - value, note: note(source, -1) },
      { account: destination, balance: destination.balance + value, note: note(destination, 1) },
    ];
  });

  protected stepIndex(step: Step): number {
    return this.steps.findIndex((s) => s.id === step);
  }

  protected primary(): void {
    if (this.step() === 'FORM') this.review();
    else if (this.step() === 'CONFIRM') this.confirm();
  }

  protected review(): void {
    this.serverError.set(null);
    if (this.valid()) this.step.set('CONFIRM');
  }

  protected edit(): void {
    if (!this.submitting()) this.step.set('FORM');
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
          this.doneAt.set(new Date());
          this.submitting.set(false);
          this.step.set('DONE');
        },
        error: (err) => {
          this.submitting.set(false);
          this.serverError.set(toErrorMessage(err));
          // Refus du serveur (solde, montant, compte) : retour a la saisie avec des soldes a jour.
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
    this.serverError.set(null);
    this.result.set(null);
    this.doneAt.set(null);
    this.step.set('FORM');
    this.reload$.next();
  }

  protected retry(): void {
    this.reload$.next();
  }

  protected time(date: Date | null): string {
    return date ? new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' }).format(date) : '';
  }

  private find(id: string): MyAccount | undefined {
    return this.accounts().find((a) => a.id === id);
  }
}
