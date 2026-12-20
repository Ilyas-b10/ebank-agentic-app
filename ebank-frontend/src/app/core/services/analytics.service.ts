import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { inject, Injectable, signal } from '@angular/core';
import { firstValueFrom, Observable, share } from 'rxjs';
import { environment } from '../../../environments/environment';
import { SKIP_GLOBAL_SPINNER } from '../interceptors/loading.interceptor';
import { AnalyticsSummary, LiveOperation, LiveStatus } from '../models/analytics.model';
import { AuthService } from '../auth/auth.service';

/**
 * analytics-service via la gateway (CONSEILLER uniquement, controle cote serveur).
 * Le flux temps reel est un SSE lu avec fetch : EventSource ne permet pas d'envoyer le jeton Keycloak.
 */
@Injectable({ providedIn: 'root' })
export class AnalyticsService {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly baseUrl = environment.gatewayUrl + environment.api.analytics;

  /** Etat de la connexion temps reel, affiche sur le tableau de bord. */
  readonly liveStatus = signal<LiveStatus>('offline');

  /**
   * Une operation par evenement SSE. Connexion partagee entre les abonnes, ouverte au premier et fermee au
   * dernier ; reconnexion automatique avec un delai croissant (1 s a 30 s) et un jeton renouvele.
   */
  readonly operations$: Observable<LiveOperation> = new Observable<LiveOperation>((subscriber) => {
    let stopped = false;
    let controller: AbortController | null = null;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let attempts = 0;

    const connect = async (): Promise<void> => {
      if (stopped) return;
      this.liveStatus.set('connecting');
      controller = new AbortController();
      try {
        const token = await firstValueFrom(this.auth.accessToken());
        const res = await fetch(`${this.baseUrl}/stream`, {
          headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream' },
          cache: 'no-store',
          signal: controller.signal,
        });
        if (!res.ok || !res.body) throw new Error(`HTTP ${res.status}`);
        this.liveStatus.set('live');
        attempts = 0;
        const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
        let buffer = '';
        for (;;) {
          const { value, done } = await reader.read();
          if (done) break;
          buffer = (buffer + value).replace(/\r\n/g, '\n');
          let end: number;
          while ((end = buffer.indexOf('\n\n')) >= 0) {
            const event = parseSseBlock(buffer.slice(0, end));
            buffer = buffer.slice(end + 2);
            if (event.name === 'operation' && event.data) {
              subscriber.next(JSON.parse(event.data) as LiveOperation);
            }
          }
        }
      } catch {
        // connexion refusee, coupee ou abandonnee : reconnexion ci-dessous (sauf arret demande)
      }
      if (stopped) return;
      this.liveStatus.set('offline');
      attempts++;
      timer = setTimeout(connect, Math.min(30_000, 1000 * 2 ** Math.min(attempts - 1, 5)));
    };

    void connect();
    return () => {
      stopped = true;
      clearTimeout(timer);
      controller?.abort();
      this.liveStatus.set('offline');
    };
  }).pipe(share());

  /** Indicateurs de la periode [from, to] (ISO-8601). */
  getSummary(from: Date, to: Date, silent = false): Observable<AnalyticsSummary> {
    return this.http.get<AnalyticsSummary>(`${this.baseUrl}/summary`, {
      params: new HttpParams().set('from', from.toISOString()).set('to', to.toISOString()),
      context: new HttpContext().set(SKIP_GLOBAL_SPINNER, silent),
    });
  }
}

/** Bloc SSE ("event: x", "data: y", lignes de commentaire ":" ignorees). */
export function parseSseBlock(block: string): { name: string; data: string } {
  let name = 'message';
  const data: string[] = [];
  for (const line of block.split('\n')) {
    if (line.startsWith(':')) continue;
    const sep = line.indexOf(':');
    const field = sep < 0 ? line : line.slice(0, sep);
    const value = sep < 0 ? '' : line.slice(sep + 1).replace(/^ /, '');
    if (field === 'event') name = value;
    else if (field === 'data') data.push(value);
  }
  return { name, data: data.join('\n') };
}
