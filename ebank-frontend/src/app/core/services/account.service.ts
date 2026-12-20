import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { BankAccount } from '../models/account.model';

@Injectable({ providedIn: 'root' })
export class AccountService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = environment.gatewayUrl + environment.api.accounts;

  getAccounts(): Observable<BankAccount[]> {
    return this.http.get<BankAccount[]>(this.baseUrl);
  }

  /** Le detail contient le client (OpenFeign) et la liste accountOperations. */
  getAccount(id: string): Observable<BankAccount> {
    return this.http.get<BankAccount>(`${this.baseUrl}/${encodeURIComponent(id)}`);
  }
}
