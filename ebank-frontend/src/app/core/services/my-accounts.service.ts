import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { MyAccount, MyAccounts, OwnTransferRequest, OwnTransferResult } from '../models/my-account.model';

/**
 * Espace client d'ebank-service (/api/accounts/me), via la gateway. Aucun identifiant client n'est envoye :
 * le serveur resout le client a partir du jeton Keycloak.
 */
@Injectable({ providedIn: 'root' })
export class MyAccountsService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = environment.gatewayUrl + environment.api.myAccounts;

  /** Comptes, soldes et solde total du client connecte. */
  getMine(): Observable<MyAccounts> {
    return this.http.get<MyAccounts>(this.baseUrl);
  }

  /** Un compte du client et son historique (404 si le compte n'est pas le sien). */
  getAccount(id: string): Observable<MyAccount> {
    return this.http.get<MyAccount>(`${this.baseUrl}/${encodeURIComponent(id)}`);
  }

  /** Virement entre deux de ses comptes (le serveur verifie l'appartenance et le solde). */
  transfer(body: OwnTransferRequest): Observable<OwnTransferResult> {
    return this.http.post<OwnTransferResult>(`${this.baseUrl}/transfer`, body);
  }

  /** Releve CSV d'un de ses comptes ; dates ISO (yyyy-MM-dd) facultatives, bornes incluses. */
  statement(id: string, from: string | null, to: string | null): Observable<Blob> {
    let params = new HttpParams();
    if (from) params = params.set('from', from);
    if (to) params = params.set('to', to);
    return this.http.get(`${this.baseUrl}/${encodeURIComponent(id)}/statement`, { params, responseType: 'blob' });
  }
}
