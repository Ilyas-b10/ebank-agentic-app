import { Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { BehaviorSubject, catchError, map, of, startWith, switchMap } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { Customer } from '../../core/models/customer.model';
import { LoadState } from '../../core/models/state.model';
import { CustomerService } from '../../core/services/customer.service';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';

/**
 * Espace client (role CLIENT). Affiche le client relie au compte Keycloak, resolu par le serveur
 * (GET /api/customers/me a partir du jeton). Le depot et le suivi des demandes arrivent en phase 3.
 */
@Component({
  selector: 'app-client-home',
  imports: [Skeleton, ErrorAlert],
  templateUrl: './client-home.html',
})
export class ClientHome {
  protected readonly auth = inject(AuthService);
  private readonly customers = inject(CustomerService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  protected readonly state = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.customers.getMe().pipe(
          map((data): LoadState<Customer> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of<LoadState<Customer>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) })),
          startWith<LoadState<Customer>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  protected retry(): void {
    this.reload$.next();
  }
}
