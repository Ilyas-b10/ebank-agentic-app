import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { BehaviorSubject, catchError, combineLatest, map, of, startWith, switchMap } from 'rxjs';
import {
  CREDIT_CHANNEL_ICONS,
  CREDIT_CHANNEL_LABELS,
  CREDIT_STATUS_CLASSES,
  CREDIT_STATUS_ICONS,
  CREDIT_STATUS_LABELS,
  CreditChannel,
  CreditDecision,
  CreditFilters,
  CreditRequest,
  CreditStatus,
} from '../../core/models/credit.model';
import { Customer } from '../../core/models/customer.model';
import { LoadState } from '../../core/models/state.model';
import { CreditService } from '../../core/services/credit.service';
import { CustomerService } from '../../core/services/customer.service';
import { formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';

const STATUSES: CreditStatus[] = ['EN_ATTENTE', 'ACCEPTEE', 'REFUSEE'];
const CHANNELS: CreditChannel[] = ['ANGULAR', 'TELEGRAM'];
const MAX_REASON = 500;

interface DecisionDialog {
  request: CreditRequest;
  decision: CreditDecision;
}

/**
 * Espace conseiller : toutes les demandes (tous canaux), filtrees cote serveur, et decisions.
 * Le serveur garantit une seule decision par demande (409 si un autre conseiller a deja decide).
 */
@Component({
  selector: 'app-credits',
  imports: [DatePipe, Skeleton, ErrorAlert],
  templateUrl: './credits.html',
})
export class Credits {
  private readonly credits = inject(CreditService);
  private readonly customerService = inject(CustomerService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  // Filtres (le statut peut venir du tableau de bord : /credits?status=EN_ATTENTE).
  protected readonly status = signal<CreditStatus | null>(
    asStatus(inject(ActivatedRoute).snapshot.queryParamMap.get('status')),
  );
  protected readonly channel = signal<CreditChannel | null>(null);
  protected readonly clientId = signal<number | null>(null);
  protected readonly from = signal<string>('');
  protected readonly to = signal<string>('');

  protected readonly periodError = computed(() =>
    this.from() && this.to() && this.from() > this.to() ? 'La date de début doit précéder la date de fin.' : null,
  );

  private readonly filters = computed<CreditFilters | null>(() =>
    this.periodError()
      ? null
      : { status: this.status(), channel: this.channel(), clientId: this.clientId(), from: this.from(), to: this.to() },
  );

  protected readonly state = toSignal(
    combineLatest([toObservable(this.filters), this.reload$]).pipe(
      switchMap(([filters]) =>
        filters === null
          ? of<LoadState<CreditRequest[]>>({ status: 'LOADED', data: [], errorMessage: null })
          : this.credits.getAll(filters).pipe(
              map((data): LoadState<CreditRequest[]> => ({ status: 'LOADED', data, errorMessage: null })),
              catchError((err) =>
                of<LoadState<CreditRequest[]>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) }),
              ),
              startWith<LoadState<CreditRequest[]>>({ status: 'LOADING', data: null, errorMessage: null }),
            ),
      ),
    ),
    { initialValue: { status: 'LOADING', data: null, errorMessage: null } as LoadState<CreditRequest[]> },
  );

  /** Noms des clients (le conseiller a le droit de lire customer-service) ; repli « Client #id » sinon. */
  protected readonly customers = toSignal(
    this.customerService.getCustomers().pipe(catchError(() => of<Customer[]>([]))),
    { initialValue: [] as Customer[] },
  );
  private readonly customerNames = computed(() => new Map(this.customers().map((c) => [c.id, c.name])));

  protected readonly hasFilters = computed(
    () => !!(this.status() || this.channel() || this.clientId() || this.from() || this.to()),
  );

  // Decision
  protected readonly dialog = signal<DecisionDialog | null>(null);
  protected readonly reason = signal('');
  protected readonly deciding = signal(false);
  protected readonly dialogError = signal<string | null>(null);
  protected readonly notice = signal<{ tone: 'success' | 'warning'; text: string } | null>(null);
  protected readonly reasonMissing = computed(
    () => this.dialog()?.decision === 'REFUSER' && !this.reason().trim(),
  );

  protected readonly statuses = STATUSES;
  protected readonly channels = CHANNELS;
  protected readonly maxReason = MAX_REASON;
  protected readonly statusLabels = CREDIT_STATUS_LABELS;
  protected readonly statusClasses = CREDIT_STATUS_CLASSES;
  protected readonly statusIcons = CREDIT_STATUS_ICONS;
  protected readonly channelLabels = CREDIT_CHANNEL_LABELS;
  protected readonly channelIcons = CREDIT_CHANNEL_ICONS;
  protected readonly formatMoney = formatMoney;

  protected customerName(id: number): string {
    return this.customerNames().get(id) ?? `Client #${id}`;
  }

  protected onClientChange(value: string): void {
    this.clientId.set(value ? Number(value) : null);
  }

  protected onChannelChange(value: string): void {
    this.channel.set((value as CreditChannel) || null);
  }

  protected resetFilters(): void {
    this.status.set(null);
    this.channel.set(null);
    this.clientId.set(null);
    this.from.set('');
    this.to.set('');
  }

  protected openDecision(request: CreditRequest, decision: CreditDecision): void {
    this.dialog.set({ request, decision });
    this.reason.set('');
    this.dialogError.set(null);
    this.notice.set(null);
  }

  /**
   * Clic hors de la fenetre : fermeture. Methode sans valeur de retour : une expression qui vaudrait false
   * dans le template ferait appeler preventDefault() par Angular, et le bouton ne soumettrait plus le formulaire.
   */
  protected onBackdropClick(event: MouseEvent): void {
    if (event.target === event.currentTarget) this.closeDecision();
  }

  protected closeDecision(): void {
    if (!this.deciding()) this.dialog.set(null);
  }

  protected confirmDecision(): void {
    const dialog = this.dialog();
    if (!dialog || this.deciding() || this.reasonMissing()) return;
    this.deciding.set(true);
    this.dialogError.set(null);
    const reason = this.reason().trim() || null;
    this.credits.decide(dialog.request.id, dialog.decision, reason).subscribe({
      next: (updated) => {
        this.deciding.set(false);
        this.dialog.set(null);
        this.notice.set({
          tone: 'success',
          text: `Demande ${updated.reference} ${updated.status === 'ACCEPTEE' ? 'acceptée' : 'refusée'}.`,
        });
        this.reload$.next();
      },
      error: (err) => {
        this.deciding.set(false);
        if (err instanceof HttpErrorResponse && err.status === 409) {
          // Un autre conseiller a deja decide : on ferme et on recharge pour afficher l'etat reel.
          this.dialog.set(null);
          this.notice.set({ tone: 'warning', text: `Demande ${dialog.request.reference} déjà traitée par ailleurs : la liste a été actualisée.` });
          this.reload$.next();
        } else {
          this.dialogError.set(toErrorMessage(err));
        }
      },
    });
  }

  protected retry(): void {
    this.reload$.next();
  }
}

function asStatus(value: string | null): CreditStatus | null {
  return STATUSES.includes(value as CreditStatus) ? (value as CreditStatus) : null;
}
