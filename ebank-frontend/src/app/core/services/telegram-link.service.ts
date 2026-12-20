import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';

/** Code a envoyer au bot avec /lier, a usage unique et limite dans le temps. */
export interface TelegramLinkCode {
  code: string;
  expiresAt: string;
  ttlSeconds: number;
}

export interface TelegramLinkStatus {
  linked: boolean;
  linkedAt: string | null;
}

/** Liaison Telegram du client connecte (credit-service, role CLIENT, client resolu a partir du jeton). */
@Injectable({ providedIn: 'root' })
export class TelegramLinkService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = environment.gatewayUrl + environment.api.telegram;

  getStatus(): Observable<TelegramLinkStatus> {
    return this.http.get<TelegramLinkStatus>(`${this.baseUrl}/link`);
  }

  newCode(): Observable<TelegramLinkCode> {
    return this.http.post<TelegramLinkCode>(`${this.baseUrl}/link-code`, null);
  }

  unlink(): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/link`);
  }
}
