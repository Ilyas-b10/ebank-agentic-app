import { afterRenderEffect, Component, computed, DestroyRef, ElementRef, inject, signal, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { catchError, of, Subscription } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { CreditSimulation } from '../../core/models/credit.model';
import { ClientChatDraft, ClientChatService } from '../../core/services/client-chat.service';
import { CreditService } from '../../core/services/credit.service';
import { formatAmount } from '../../core/utils/amount';
import { toErrorMessage } from '../../core/utils/http-error';
import { SimpleMarkdownPipe } from '../../shared/simple-markdown.pipe';
import { EbLogo } from '../../ui/brand';
import { EbIcon } from '../../ui/icon';
import { durationWords } from '../credit-simulator/credit-simulator';

/** Issue d'un brouillon, rangee sur le message qui le porte (et donc dans l'historique local). */
type DraftOutcome = 'done' | 'cancelled' | 'failed';

/** Etat affiche par la carte de confirmation. */
export type DraftCardState = 'pending' | 'saving' | 'cancelling' | 'done' | 'cancelled' | 'failed' | 'expired' | 'replaced';

interface ClientMessage {
  id: string;
  role: 'user' | 'bot';
  content: string;
  timestamp: string;
  pending?: boolean;
  error?: boolean;
  /** Brouillon a confirmer, propose dans la carte avec Confirmer / Annuler. */
  draft?: ClientChatDraft | null;
  draftOutcome?: DraftOutcome;
  draftReference?: string | null;
  /** Reference d'une demande enregistree par ce message. */
  reference?: string | null;
}

/** Textes envoyes par les boutons : reconnus par le code du chatbot comme un « oui » / « non » explicite. */
const CONFIRM_TEXT = 'Oui, je confirme';
const CANCEL_TEXT = 'Non';

/**
 * Duree de vie d'un brouillon cote serveur (credit.telegram.draft-ttl=15m dans credit-service). L'API ne renvoie
 * pas l'heure d'expiration : la carte la deduit de l'heure de la reponse qui a propose le brouillon.
 */
export const DRAFT_TTL_MINUTES = 15;

/**
 * Assistant IA de l'espace client (role CLIENT, maquette Assistant) : messages de l'assistant en texte simple,
 * messages du client en bulles, et carte de confirmation distincte pour un brouillon de demande de credit.
 * Le client est identifie par son jeton cote serveur ; l'historique local est range par compte Keycloak.
 */
@Component({
  selector: 'app-client-assistant',
  imports: [RouterLink, SimpleMarkdownPipe, EbIcon, EbLogo],
  templateUrl: './client-assistant.html',
  styleUrl: './client-assistant.scss',
})
export class ClientAssistant {
  private readonly chat = inject(ClientChatService);
  private readonly credits = inject(CreditService);
  private readonly auth = inject(AuthService);
  private readonly scroller = viewChild<ElementRef<HTMLElement>>('scroller');
  private readonly inputEl = viewChild<ElementRef<HTMLTextAreaElement>>('inputEl');
  private subscription?: Subscription;

  private readonly storageKey = computed(() => 'ebank-client-assistant-' + (this.auth.username() || 'anonyme'));

  protected readonly conversationId = signal(this.loadConversationId());
  protected readonly messages = signal<ClientMessage[]>(this.loadHistory());
  protected readonly draftText = signal('');
  protected readonly busy = signal(false);
  /** Message portant le brouillon sur lequel le client vient d'agir, et son geste. */
  private readonly acting = signal<{ id: string; action: 'confirm' | 'cancel' } | null>(null);
  /** Heure courante, rafraichie toutes les 30 s pour le compte a rebours d'expiration. */
  protected readonly now = signal(Date.now());
  /** Mensualite indicative de chaque brouillon (meme calcul serveur que le simulateur). */
  protected readonly simulations = signal<Record<string, CreditSimulation | null>>({});

  /** Seul le dernier message de l'assistant peut porter une carte active. */
  protected readonly lastBotId = computed(() => [...this.messages()].reverse().find((m) => m.role === 'bot' && !m.pending)?.id);

  protected readonly suggestions = ['Mes derniers dépôts', 'Où en sont mes demandes ?', 'Mes retraits du mois'];

  protected readonly money = formatAmount;
  protected readonly words = durationWords;

  constructor() {
    afterRenderEffect(() => {
      this.messages();
      const el = this.scroller()?.nativeElement;
      el?.scrollTo?.({ top: el.scrollHeight, behavior: 'smooth' });
    });
    const timer = setInterval(() => this.now.set(Date.now()), 30_000);
    const destroyRef = inject(DestroyRef);
    destroyRef.onDestroy(() => {
      clearInterval(timer);
      this.subscription?.unsubscribe();
    });
    for (const m of this.messages()) if (m.draft) this.simulate(m.id, m.draft);
  }

  protected cardState(m: ClientMessage): DraftCardState {
    if (m.draftOutcome) return m.draftOutcome;
    const acting = this.acting();
    if (acting?.id === m.id) return acting.action === 'confirm' ? 'saving' : 'cancelling';
    if (this.minutesLeft(m) <= 0) return 'expired';
    return m.id === this.lastBotId() ? 'pending' : 'replaced';
  }

  protected minutesLeft(m: ClientMessage): number {
    const expires = new Date(m.timestamp).getTime() + DRAFT_TTL_MINUTES * 60_000;
    return Math.min(DRAFT_TTL_MINUTES, Math.ceil((expires - this.now()) / 60_000));
  }

  protected send(text = this.draftText()): void {
    const query = text.trim();
    if (!query || this.busy()) return;
    const now = new Date().toISOString();
    const botId = crypto.randomUUID();
    this.messages.update((m) => [
      ...m,
      { id: crypto.randomUUID(), role: 'user', content: query, timestamp: now },
      { id: botId, role: 'bot', content: '', pending: true, timestamp: now },
    ]);
    this.draftText.set('');
    this.busy.set(true);

    this.subscription = this.chat.send(query, this.conversationId()).subscribe({
      next: (res) => {
        this.now.set(Date.now());
        this.settleDraft(res.createdReference);
        this.patch(botId, {
          content: res.response ?? '',
          pending: false,
          draft: res.pendingDraft,
          reference: res.createdReference,
          timestamp: new Date().toISOString(),
        });
        if (res.pendingDraft) this.simulate(botId, res.pendingDraft);
      },
      error: (err) => {
        this.acting.set(null);
        this.patch(botId, { content: "Désolé, je n'ai pas pu répondre. " + toErrorMessage(err), pending: false, error: true });
        this.finish();
      },
      complete: () => this.finish(),
    });
  }

  protected confirmDraft(m: ClientMessage): void {
    if (this.busy()) return;
    this.acting.set({ id: m.id, action: 'confirm' });
    this.send(CONFIRM_TEXT);
  }

  protected cancelDraft(m: ClientMessage): void {
    if (this.busy()) return;
    this.acting.set({ id: m.id, action: 'cancel' });
    this.send(CANCEL_TEXT);
  }

  protected newConversation(): void {
    this.subscription?.unsubscribe();
    this.busy.set(false);
    this.acting.set(null);
    this.chat.forget(this.conversationId()).subscribe({ error: () => undefined });
    const id = 'conv-' + crypto.randomUUID();
    this.conversationId.set(id);
    this.messages.set([]);
    localStorage.setItem(this.storageKey() + '-id', id);
    localStorage.removeItem(this.storageKey() + '-history');
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault();
      this.send();
    }
  }

  /** Une fois la reponse recue, la carte sur laquelle le client a agi garde son issue. */
  private settleDraft(reference: string | null): void {
    const acting = this.acting();
    if (!acting) return;
    const outcome: DraftOutcome = acting.action === 'cancel' ? 'cancelled' : reference ? 'done' : 'failed';
    this.patch(acting.id, { draftOutcome: outcome, draftReference: reference });
    this.acting.set(null);
  }

  private simulate(id: string, draft: ClientChatDraft): void {
    this.credits
      .simulate(draft.amount, draft.durationMonths)
      .pipe(catchError(() => of(null)))
      .subscribe((s) => this.simulations.update((all) => ({ ...all, [id]: s })));
  }

  private patch(id: string, patch: Partial<ClientMessage>): void {
    this.messages.update((m) => m.map((msg) => (msg.id === id ? { ...msg, ...patch } : msg)));
  }

  private finish(): void {
    this.busy.set(false);
    const done = this.messages().filter((m) => !m.pending).slice(-50);
    localStorage.setItem(this.storageKey() + '-history', JSON.stringify(done));
    this.inputEl()?.nativeElement.focus();
  }

  private loadConversationId(): string {
    const key = this.storageKey() + '-id';
    let id = localStorage.getItem(key);
    if (!id) {
      id = 'conv-' + crypto.randomUUID();
      localStorage.setItem(key, id);
    }
    return id;
  }

  private loadHistory(): ClientMessage[] {
    try {
      return JSON.parse(localStorage.getItem(this.storageKey() + '-history') ?? '[]');
    } catch {
      return [];
    }
  }
}
