import { HttpClient, HttpContext, HttpEvent, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { SKIP_GLOBAL_SPINNER } from '../interceptors/loading.interceptor';

const CONVERSATION_KEY = 'ebank-conversation-id';

@Injectable({ providedIn: 'root' })
export class ChatService {
  private readonly http = inject(HttpClient);
  private readonly url = environment.gatewayUrl + environment.api.chatStream;

  /** conversationId genere une fois puis garde dans localStorage. */
  getConversationId(): string {
    let id = localStorage.getItem(CONVERSATION_KEY);
    if (!id) {
      id = this.newConversationId();
    }
    return id;
  }

  newConversationId(): string {
    const id = 'web-' + crypto.randomUUID();
    localStorage.setItem(CONVERSATION_KEY, id);
    return id;
  }

  /**
   * GET /api/chat/stream en evenements HTTP : DownloadProgress porte le texte partiel
   * (partialText), Response porte le texte final.
   * Le spinner global est ignore : le chat affiche son propre indicateur.
   */
  stream(query: string, conversationId: string): Observable<HttpEvent<string>> {
    return this.http.get(this.url, {
      params: new HttpParams().set('query', query).set('conversationId', conversationId),
      observe: 'events',
      reportProgress: true,
      responseType: 'text',
      context: new HttpContext().set(SKIP_GLOBAL_SPINNER, true),
    });
  }
}
