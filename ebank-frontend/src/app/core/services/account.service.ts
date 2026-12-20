import { HttpClient, HttpContext } from '@angular/common/http';
import { SKIP_GLOBAL_SPINNER } from '../interceptors/loading.interceptor';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { BankAccount } from '../models/account.model';

@Injectable({ providedIn: 'root' })
export class AccountService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = environment.gatewayUrl + environment.api.accounts;

  /** silent = rafraichissement en arriere-plan (temps reel) : pas de spinner global. */
  getAccounts(silent = false): Observable<BankAccount[]> {
    return this.http.get<BankAccount[]>(this.baseUrl, { context: new HttpContext().set(SKIP_GLOBAL_SPINNER, silent) });
  }

  /** Le detail contient le client (OpenFeign) et la liste accountOperations. */
  getAccount(id: string): Observable<BankAccount> {
    return this.http.get<BankAccount>(`${this.baseUrl}/${encodeURIComponent(id)}`);
  }
}
