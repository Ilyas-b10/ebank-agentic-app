import { DatePipe } from '@angular/common';
import { afterRenderEffect, Component, computed, DestroyRef, ElementRef, inject, signal, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { formatDuration } from '../../core/models/credit.model';
import { ClientChatDraft, ClientChatService } from '../../core/services/client-chat.service';
import { formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { SimpleMarkdownPipe } from '../../shared/simple-markdown.pipe';

interface ClientMessage {
  id: string;
  role: 'user' | 'bot';
  content: string;
  timestamp: string;
  pending?: boolean;
  error?: boolean;
  /** Brouillon a confirmer, propose avec les boutons Confirmer / Annuler. */
  draft?: ClientChatDraft | null;
  /** Reference d'une demande enregistree par ce message. */
  reference?: string | null;
}

/** Textes envoyes par les boutons : reconnus par le code du chatbot comme un « oui » / « non » explicite. */
const CONFIRM_TEXT = 'Oui, je confirme';
const CANCEL_TEXT = 'Non';

/**
 * Assistant IA de l'espace client (role CLIENT) : ses comptes, ses operations, ses demandes de credit, et le depot
 * d'une demande avec brouillon puis confirmation explicite. Le client est identifie par son jeton cote serveur ;
 * l'historique local est range par compte Keycloak (aucun melange entre deux clients sur le meme navigateur).
 */
@Component({
  selector: 'app-client-assistant',
  imports: [DatePipe, RouterLink, SimpleMarkdownPipe],
  templateUrl: './client-assistant.html',
})
export class ClientAssistant {
  private readonly chat = inject(ClientChatService);
  private readonly auth = inject(AuthService);
  private readonly scroller = viewChild<ElementRef<HTMLElement>>('scroller');
  private readonly inputEl = viewChild<ElementRef<HTMLTextAreaElement>>('inputEl');
  private subscription?: Subscription;

  private readonly storageKey = computed(() => 'ebank-client-assistant-' + (this.auth.username() || 'anonyme'));

  protected readonly conversationId = signal(this.loadConversationId());
  protected readonly messages = signal<ClientMessage[]>(this.loadHistory());
  protected readonly draftText = signal('');
  protected readonly busy = signal(false);

  /** Seul le dernier message de l'assistant peut porter des boutons de confirmation actifs. */
  protected readonly lastBotId = computed(() => [...this.messages()].reverse().find((m) => m.role === 'bot')?.id);

  protected readonly suggestions = [
    { icon: 'bi-wallet2', text: 'Quels sont mes comptes et leurs soldes ?' },
    { icon: 'bi-arrow-down-left', text: 'Montre mes 5 derniers dépôts' },
    { icon: 'bi-arrow-up-right', text: 'Quels sont mes derniers retraits sur mon compte courant ?' },
    { icon: 'bi-cash-coin', text: 'Où en sont mes demandes de crédit ?' },
    { icon: 'bi-file-earmark-plus', text: 'Je voudrais un crédit de 80 000 MAD sur 5 ans' },
  ];

  protected readonly formatMoney = formatMoney;
  protected readonly formatDuration = formatDuration;

  constructor() {
    afterRenderEffect(() => {
      this.messages();
      const el = this.scroller()?.nativeElement;
      if (el) el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' });
    });
    inject(DestroyRef).onDestroy(() => this.subscription?.unsubscribe());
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
      next: (res) =>
        this.patch(botId, {
          content: res.response ?? '',
          pending: false,
          draft: res.pendingDraft,
          reference: res.createdReference,
          timestamp: new Date().toISOString(),
        }),
      error: (err) => {
        this.patch(botId, { content: "Désolé, je n'ai pas pu répondre. " + toErrorMessage(err), pending: false, error: true });
        this.finish();
      },
      complete: () => this.finish(),
    });
  }

  protected confirmDraft(): void {
    this.send(CONFIRM_TEXT);
  }

  protected cancelDraft(): void {
    this.send(CANCEL_TEXT);
  }

  protected newConversation(): void {
    this.subscription?.unsubscribe();
    this.busy.set(false);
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
