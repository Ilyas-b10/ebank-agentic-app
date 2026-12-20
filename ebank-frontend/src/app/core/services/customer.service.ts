import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { Customer } from '../models/customer.model';

@Injectable({ providedIn: 'root' })
export class CustomerService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = environment.gatewayUrl + environment.api.customers;

  getCustomers(): Observable<Customer[]> {
    return this.http.get<Customer[]>(this.baseUrl);
  }

  /** Client relie au compte connecte (role CLIENT). */
  getMe(): Observable<Customer> {
    return this.http.get<Customer>(environment.gatewayUrl + environment.api.me);
  }
}
