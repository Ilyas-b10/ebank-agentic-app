import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { BehaviorSubject, catchError, combineLatest, distinctUntilChanged, map, of, startWith, switchMap } from 'rxjs';
import {
  CREDIT_CHANNEL_LABELS,
  CreditChannel,
  CreditDecision,
  CreditFilters,
  CreditRequest,
  CreditSimulation,
  CreditStats,
  CreditStatus,
} from '../../core/models/credit.model';
import { Customer } from '../../core/models/customer.model';
import { LoadState } from '../../core/models/state.model';
import { CreditService } from '../../core/services/credit.service';
import { CustomerService } from '../../core/services/customer.service';
import { formatAmount } from '../../core/utils/amount';
import { isServiceUnavailable, toErrorMessage } from '../../core/utils/http-error';
import { ChipOption, EbChipGroup } from '../../ui/chip-group';
import { EbIcon } from '../../ui/icon';
import { EbStateMessage } from '../../ui/state-message';
import { EbStatusBadge } from '../../ui/status-badge';
import { durationWords } from '../credit-simulator/credit-simulator';

const STATUSES: CreditStatus[] = ['EN_ATTENTE', 'ACCEPTEE', 'REFUSEE'];
const MAX_REASON = 500;

type StatusFilter = CreditStatus | 'ALL';
type ChannelFilter = CreditChannel | 'ALL';

/** Retour de la derniere decision, affiche dans le panneau. */
type Outcome = { kind: 'saved' } | { kind: 'conflict' } | { kind: 'error'; message: string };

/** Comparaison sans casse ni accents : « idrissi » trouve « Idrissi », « benali » trouve « Bénali ». */
export function normalize(text: string): string {
  return text.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim();
}

/**
 * Espace conseiller (maquette ConseillerCredits) : toutes les demandes (tous canaux) filtrees cote serveur par
 * statut, canal et periode, recherche par nom dans la liste chargee, et panneau de decision a cote du tableau.
 * Le serveur garantit une seule decision par demande (409 si un autre conseiller a deja decide).
 */
@Component({
  selector: 'app-credits',
  imports: [EbChipGroup, EbIcon, EbStateMessage, EbStatusBadge],
  templateUrl: './credits.html',
  styleUrl: './credits.scss',
})
export class Credits {
  private readonly credits = inject(CreditService);
  private readonly customerService = inject(CustomerService);
  private readonly route = inject(ActivatedRoute);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  // ---- Filtres (le statut peut venir du tableau de bord : /credits?status=EN_ATTENTE&demande=12) ----
  protected readonly statusOptions: ChipOption<StatusFilter>[] = [
    { value: 'EN_ATTENTE', label: 'En attente' },
    { value: 'ACCEPTEE', label: 'Acceptées' },
    { value: 'REFUSEE', label: 'Refusées' },
    { value: 'ALL', label: 'Toutes' },
  ];
  protected readonly channelOptions: ChipOption<ChannelFilter>[] = [
    { value: 'ALL', label: 'Tous les canaux' },
    { value: 'ANGULAR', label: 'Web' },
    { value: 'TELEGRAM', label: 'Telegram' },
  ];
  protected readonly status = signal<StatusFilter>(asStatus(this.route.snapshot.queryParamMap.get('status')) ?? 'ALL');
  protected readonly channel = signal<ChannelFilter>('ALL');
  protected readonly query = signal('');
  protected readonly from = signal('');
  protected readonly to = signal('');

  protected readonly periodError = computed(() =>
    this.from() && this.to() && this.from() > this.to() ? 'La date de début doit précéder la date de fin.' : null,
  );

  private readonly filters = computed<CreditFilters | null>(() =>
    this.periodError()
      ? null
      : {
          status: this.status() === 'ALL' ? null : (this.status() as CreditStatus),
          channel: this.channel() === 'ALL' ? null : (this.channel() as CreditChannel),
          from: this.from(),
          to: this.to(),
        },
  );

  protected readonly state = toSignal(
    combineLatest([toObservable(this.filters), this.reload$]).pipe(
      switchMap(([filters]) =>
        filters === null
          ? of<LoadState<CreditRequest[]>>({ status: 'LOADED', data: [], errorMessage: null })
          : this.credits.getAll(filters).pipe(
              map((data): LoadState<CreditRequest[]> => ({ status: 'LOADED', data, errorMessage: null })),
              catchError((err) =>
                of<LoadState<CreditRequest[]>>({
                  status: 'ERROR',
                  data: null,
                  errorMessage: toErrorMessage(err),
                  unavailable: isServiceUnavailable(err),
                }),
              ),
              startWith<LoadState<CreditRequest[]>>({ status: 'LOADING', data: null, errorMessage: null }),
            ),
      ),
    ),
    { initialValue: { status: 'LOADING', data: null, errorMessage: null } as LoadState<CreditRequest[]> },
  );

  /** Dernier resultat charge : le tableau reste affiche pendant un rechargement apres decision. */
  private readonly lastRequests = linkedSignal<LoadState<CreditRequest[]>, CreditRequest[]>({
    source: this.state,
    computation: (s, previous) => s.data ?? (s.status === 'LOADING' ? (previous?.value ?? []) : []),
  });

  /** Noms des clients (le conseiller a le droit de lire customer-service) ; repli « Client #id » sinon. */
  protected readonly customers = toSignal(
    this.customerService.getCustomers().pipe(catchError(() => of<Customer[]>([]))),
    { initialValue: [] as Customer[] },
  );
  private readonly customerNames = computed(() => new Map(this.customers().map((c) => [c.id, c.name])));

  /** Recherche par nom (ou reference) dans la liste chargee. */
  protected readonly rows = computed(() => {
    const q = normalize(this.query());
    const list = this.lastRequests();
    if (!q) return list;
    return list.filter((r) => normalize(this.customerName(r.clientId)).includes(q) || normalize(r.reference).includes(q));
  });

  /** Nombre de demandes en attente, tous canaux (meme indicateur que le tableau de bord). */
  protected readonly stats = toSignal(
    this.reload$.pipe(
      switchMap(() => this.credits.getStats(null, null).pipe(catchError(() => of<CreditStats | null>(null)))),
    ),
    { initialValue: null },
  );

  protected readonly hasFilters = computed(
    () => this.status() !== 'ALL' || this.channel() !== 'ALL' || !!this.query() || !!this.from() || !!this.to(),
  );

  // ---- Selection et decision ----
  protected readonly selectedId = signal<number | null>(numberOrNull(this.route.snapshot.queryParamMap.get('demande')));
  /** Demande choisie, relue dans la liste a chaque rechargement (statut a jour apres une decision ou un 409). */
  protected readonly selected = linkedSignal<CreditRequest | null>(() => {
    const id = this.selectedId();
    return id === null ? null : (this.lastRequests().find((r) => r.id === id) ?? null);
  });
  protected readonly choice = signal<CreditDecision | null>(null);
  protected readonly reason = signal('');
  protected readonly triedSave = signal(false);
  protected readonly deciding = signal(false);
  protected readonly outcome = signal<Outcome | null>(null);

  protected readonly reasonError = computed(() =>
    this.triedSave() && this.choice() && !this.reason().trim()
      ? `Indiquez le motif ${this.choice() === 'REFUSER' ? 'du refus' : 'de l’acceptation'} : le client le verra.`
      : null,
  );

  protected readonly saveLabel = computed(() => {
    if (this.deciding()) return 'Enregistrement…';
    if (!this.choice()) return 'Choisissez une décision';
    return this.choice() === 'REFUSER' ? 'Refuser la demande' : 'Accepter la demande';
  });

  /** Mensualite indicative de la demande choisie (meme calcul serveur que le simulateur). */
  protected readonly simulation = toSignal(
    toObservable(this.selected).pipe(
      map((r) => (r ? `${r.amount}|${r.durationMonths}` : null)),
      distinctUntilChanged(),
      switchMap((key) => {
        if (!key) return of(null);
        const [amount, months] = key.split('|').map(Number);
        return this.credits.simulate(amount, months).pipe(catchError(() => of<CreditSimulation | null>(null)));
      }),
    ),
    { initialValue: null },
  );

  protected readonly maxReason = MAX_REASON;
  protected readonly channelLabels = CREDIT_CHANNEL_LABELS;
  protected readonly money = formatAmount;
  protected readonly words = durationWords;

  constructor() {
    // Les filtres serveur ne changent pas la demande choisie si elle reste dans la liste.
    toObservable(this.filters).subscribe(() => this.outcome.set(null));
  }

  protected customerName(id: number): string {
    return this.customerNames().get(id) ?? `Client #${id}`;
  }

  protected rowAria(r: CreditRequest): string {
    return `${r.reference}, ${this.customerName(r.clientId)}, ${this.money(r.amount, 0)} MAD sur ${r.durationMonths} mois, ${this.channelLabels[r.channel]}`;
  }

  protected select(r: CreditRequest): void {
    if (this.deciding()) return;
    this.selectedId.set(r.id);
    this.choice.set(null);
    this.reason.set('');
    this.triedSave.set(false);
    this.outcome.set(null);
  }

  protected choose(decision: CreditDecision): void {
    this.choice.set(decision);
    this.outcome.set(null);
  }

  protected resetFilters(): void {
    this.status.set('ALL');
    this.channel.set('ALL');
    this.query.set('');
    this.from.set('');
    this.to.set('');
  }

  protected save(): void {
    const request = this.selected();
    const decision = this.choice();
    if (!request || !decision || this.deciding()) return;
    this.triedSave.set(true);
    if (this.reasonError()) return;
    this.deciding.set(true);
    this.outcome.set(null);
    this.credits.decide(request.id, decision, this.reason().trim() || null).subscribe({
      next: (updated) => {
        this.deciding.set(false);
        this.selected.set(updated);
        this.outcome.set({ kind: 'saved' });
        this.reload$.next();
      },
      error: (err) => {
        this.deciding.set(false);
        if (err instanceof HttpErrorResponse && err.status === 409) {
          // Un autre conseiller a deja decide : la fiche affichera la decision retenue apres rechargement.
          this.outcome.set({ kind: 'conflict' });
          this.reload$.next();
        } else {
          this.outcome.set({ kind: 'error', message: toErrorMessage(err) });
        }
      },
    });
  }

  protected retry(): void {
    this.reload$.next();
  }

  protected shortDate(iso: string): string {
    return new Intl.DateTimeFormat('fr-FR', { day: 'numeric', month: 'short' }).format(new Date(iso));
  }

  protected longDate(iso: string): string {
    return new Intl.DateTimeFormat('fr-FR', { day: 'numeric', month: 'long', year: 'numeric', hour: '2-digit', minute: '2-digit' }).format(
      new Date(iso),
    );
  }
}

function asStatus(value: string | null): CreditStatus | null {
  return STATUSES.includes(value as CreditStatus) ? (value as CreditStatus) : null;
}

function numberOrNull(value: string | null): number | null {
  const n = Number(value);
  return value && Number.isInteger(n) ? n : null;
}
