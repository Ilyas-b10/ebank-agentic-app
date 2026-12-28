import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { MonthlyStatement, StatementDetail, StatementRun } from '../models/statement.model';

/** Releves mensuels (statement-service, via la gateway). Le serveur resout le client a partir du jeton. */
@Injectable({ providedIn: 'root' })
export class StatementService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = environment.gatewayUrl + environment.api.statements;

  /** CLIENT : ses releves, du plus recent au plus ancien. */
  getMine(): Observable<MonthlyStatement[]> {
    return this.http.get<MonthlyStatement[]>(`${this.baseUrl}/me`);
  }

  getOne(id: number): Observable<StatementDetail> {
    return this.http.get<StatementDetail>(`${this.baseUrl}/me/${id}`);
  }

  getPdf(id: number): Observable<Blob> {
    return this.http.get(`${this.baseUrl}/me/${id}/pdf`, { responseType: 'blob' });
  }

  /** CONSEILLER : lance le job pour un mois termine et attend le resultat. */
  run(month: string): Observable<StatementRun> {
    return this.http.post<StatementRun>(`${this.baseUrl}/runs`, null, { params: new HttpParams().set('month', month) });
  }

  getRuns(): Observable<StatementRun[]> {
    return this.http.get<StatementRun[]>(`${this.baseUrl}/runs`);
  }
}
