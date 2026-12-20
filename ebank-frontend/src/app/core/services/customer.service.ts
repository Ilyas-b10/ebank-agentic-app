import { HttpClient, HttpContext } from '@angular/common/http';
import { SKIP_GLOBAL_SPINNER } from '../interceptors/loading.interceptor';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { Customer } from '../models/customer.model';

@Injectable({ providedIn: 'root' })
export class CustomerService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = environment.gatewayUrl + environment.api.customers;

  /** silent = rafraichissement en arriere-plan (temps reel) : pas de spinner global. */
  getCustomers(silent = false): Observable<Customer[]> {
    return this.http.get<Customer[]>(this.baseUrl, { context: new HttpContext().set(SKIP_GLOBAL_SPINNER, silent) });
  }

  /** Client relie au compte connecte (role CLIENT). */
  getMe(): Observable<Customer> {
    return this.http.get<Customer>(environment.gatewayUrl + environment.api.me);
  }
}
