import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { SKIP_GLOBAL_SPINNER } from '../interceptors/loading.interceptor';

/** Brouillon de demande de credit en attente de confirmation (rien n'est enregistre avant). */
export interface ClientChatDraft {
  amount: number;
  durationMonths: number;
}

/** POST /api/chat (role CLIENT) : reponse de l'assistant de l'espace client. */
export interface ClientChatResponse {
  conversationId: string;
  response: string;
  pendingDraft: ClientChatDraft | null;
  createdReference: string | null;
}

/**
 * Assistant IA de l'espace client. Le corps ne contient que le message et l'identifiant de conversation :
 * le serveur identifie le client par son jeton, et ses outils ne voient que les donnees de ce client.
 */
@Injectable({ providedIn: 'root' })
export class ClientChatService {
  private readonly http = inject(HttpClient);
  private readonly url = environment.gatewayUrl + environment.api.chat;

  send(query: string, conversationId: string): Observable<ClientChatResponse> {
    return this.http.post<ClientChatResponse>(
      this.url,
      { query, conversationId },
      { context: new HttpContext().set(SKIP_GLOBAL_SPINNER, true) },
    );
  }

  /** Oublie la conversation cote serveur (nouvelle conversation). */
  forget(conversationId: string): Observable<void> {
    return this.http.delete<void>(this.url, {
      params: new HttpParams().set('conversationId', conversationId),
      context: new HttpContext().set(SKIP_GLOBAL_SPINNER, true),
    });
  }
}
