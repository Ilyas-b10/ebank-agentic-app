import { DatePipe } from '@angular/common';
import {
  afterRenderEffect, Component, DestroyRef, ElementRef, inject, signal, viewChild,
} from '@angular/core';
import { HttpDownloadProgressEvent, HttpEventType } from '@angular/common/http';
import { Subscription } from 'rxjs';
import { ChatMessage } from '../../core/models/chat-message.model';
import { ChatService } from '../../core/services/chat.service';
import { toErrorMessage } from '../../core/utils/http-error';
import { SimpleMarkdownPipe } from '../../shared/simple-markdown.pipe';

const HISTORY_PREFIX = 'ebank-chat-history-';

@Component({
  selector: 'app-bot',
  imports: [DatePipe, SimpleMarkdownPipe],
  templateUrl: './bot.html',
})
export class Bot {
  private readonly chatService = inject(ChatService);
  private readonly scroller = viewChild<ElementRef<HTMLElement>>('scroller');
  private readonly inputEl = viewChild<ElementRef<HTMLTextAreaElement>>('inputEl');
  private subscription?: Subscription;

  protected readonly conversationId = signal(this.chatService.getConversationId());
  protected readonly messages = signal<ChatMessage[]>(this.loadHistory(this.conversationId()));
  protected readonly draft = signal('');
  protected readonly busy = signal(false);

  protected readonly suggestions = [
    { icon: 'bi-people', text: 'Liste des clients' },
    { icon: 'bi-wallet2', text: 'Quels sont les comptes du client 1 ?' },
    { icon: 'bi-cash-coin', text: 'Quel est le solde total des comptes du client 1 ?' },
    { icon: 'bi-clock-history', text: 'Montre les dernières opérations du premier compte de Mohamed' },
    { icon: 'bi-piggy-bank', text: "Liste des comptes d'épargne avec leur solde" },
  ];

  constructor() {
    // Defilement automatique vers le dernier message
    afterRenderEffect(() => {
      this.messages();
      const el = this.scroller()?.nativeElement;
      if (el) el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' });
    });
    inject(DestroyRef).onDestroy(() => this.subscription?.unsubscribe());
  }

  protected send(text = this.draft()): void {
    const query = text.trim();
    if (!query || this.busy()) return;

    const now = new Date().toISOString();
    const botId = crypto.randomUUID();
    this.messages.update((m) => [
      ...m,
      { id: crypto.randomUUID(), role: 'user', content: query, timestamp: now },
      { id: botId, role: 'bot', content: '', streaming: true, timestamp: now },
    ]);
    this.draft.set('');
    this.busy.set(true);

    this.subscription = this.chatService.stream(query, this.conversationId()).subscribe({
      next: (event) => {
        if (event.type === HttpEventType.DownloadProgress) {
          // Texte partiel : tout ce qui a ete recu depuis le debut de la reponse
          const partial = (event as HttpDownloadProgressEvent).partialText ?? '';
          this.patchBot(botId, { content: partial });
        } else if (event.type === HttpEventType.Response) {
          // Texte final
          this.patchBot(botId, { content: event.body ?? '', streaming: false });
        }
      },
      error: (err) => {
        this.patchBot(botId, {
          content: "Désolé, je n'ai pas pu répondre. " + toErrorMessage(err),
          streaming: false,
          error: true,
        });
        this.finish();
      },
      complete: () => this.finish(),
    });
  }

  protected stop(): void {
    this.subscription?.unsubscribe();
    this.messages.update((m) =>
      m.map((msg) =>
        msg.streaming ? { ...msg, streaming: false, content: msg.content + (msg.content ? '\n\n' : '') + '*(réponse interrompue)*' } : msg,
      ),
    );
    this.finish();
  }

  protected newConversation(): void {
    this.stop();
    localStorage.removeItem(HISTORY_PREFIX + this.conversationId());
    this.conversationId.set(this.chatService.newConversationId());
    this.messages.set([]);
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault();
      this.send();
    }
  }

  private patchBot(id: string, patch: Partial<ChatMessage>): void {
    this.messages.update((m) => m.map((msg) => (msg.id === id ? { ...msg, ...patch } : msg)));
  }

  private finish(): void {
    this.busy.set(false);
    this.saveHistory();
    this.inputEl()?.nativeElement.focus();
  }

  private loadHistory(conversationId: string): ChatMessage[] {
    try {
      return JSON.parse(localStorage.getItem(HISTORY_PREFIX + conversationId) ?? '[]');
    } catch {
      return [];
    }
  }

  private saveHistory(): void {
    const finished = this.messages().filter((m) => !m.streaming).slice(-50);
    localStorage.setItem(HISTORY_PREFIX + this.conversationId(), JSON.stringify(finished));
  }
}
