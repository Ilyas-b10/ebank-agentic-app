import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { SKIP_GLOBAL_SPINNER } from '../interceptors/loading.interceptor';
import {
  CreditDecision,
  CreditFilters,
  CreditRequest,
  CreditRules,
  CreditSimulation,
  CreditStats,
  SubmitCreditRequest,
} from '../models/credit.model';

/** credit-service via la gateway. Les droits sont appliques cote serveur (jeton Keycloak). */
@Injectable({ providedIn: 'root' })
export class CreditService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = environment.gatewayUrl + environment.api.credits;

  /** CLIENT ou CONSEILLER : bornes de saisie. */
  getRules(): Observable<CreditRules> {
    return this.http.get<CreditRules>(`${this.baseUrl}/rules`);
  }

  /** CLIENT ou CONSEILLER : simulation (memes regles que le depot ; 400 si la saisie sort des regles). */
  simulate(amount: number, durationMonths: number): Observable<CreditSimulation> {
    return this.http.get<CreditSimulation>(`${this.baseUrl}/simulation`, {
      params: toParams({ amount, durationMonths }),
      context: new HttpContext().set(SKIP_GLOBAL_SPINNER, true),
    });
  }

  /** CLIENT : depot (canal Web). */
  submit(body: SubmitCreditRequest): Observable<CreditRequest> {
    return this.http.post<CreditRequest>(this.baseUrl, body);
  }

  /** CLIENT : ses propres demandes (identite resolue par le serveur). */
  getMine(): Observable<CreditRequest[]> {
    return this.http.get<CreditRequest[]>(`${this.baseUrl}/me`);
  }

  /** CONSEILLER : toutes les demandes, filtrees cote serveur. */
  getAll(filters: CreditFilters = {}): Observable<CreditRequest[]> {
    return this.http.get<CreditRequest[]>(this.baseUrl, { params: toParams(filters) });
  }

  /** CONSEILLER : accepter ou refuser (motif obligatoire pour un refus). */
  decide(id: number, decision: CreditDecision, reason: string | null): Observable<CreditRequest> {
    return this.http.put<CreditRequest>(`${this.baseUrl}/${id}/decision`, { decision, reason });
  }

  /** CONSEILLER : indicateurs sur la periode de depot. */
  getStats(from: string | null, to: string | null): Observable<CreditStats> {
    return this.http.get<CreditStats>(`${this.baseUrl}/stats`, { params: toParams({ from, to }) });
  }
}

function toParams(values: object): HttpParams {
  let params = new HttpParams();
  for (const [key, value] of Object.entries(values)) {
    if (value !== null && value !== undefined && value !== '') {
      params = params.set(key, String(value));
    }
  }
  return params;
}
