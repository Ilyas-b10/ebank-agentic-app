import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, startWith, switchMap } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { CreditRequest } from '../../core/models/credit.model';
import { Customer } from '../../core/models/customer.model';
import { LoadState } from '../../core/models/state.model';
import { CreditService } from '../../core/services/credit.service';
import { CustomerService } from '../../core/services/customer.service';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';
import { TelegramLinkCard } from '../../shared/telegram-link-card';

/**
 * Espace client (role CLIENT). Affiche le client relie au compte Keycloak, resolu par le serveur
 * (GET /api/customers/me a partir du jeton), et un resume de ses demandes de credit (GET /api/credits/me).
 */
@Component({
  selector: 'app-client-home',
  imports: [RouterLink, Skeleton, ErrorAlert, TelegramLinkCard],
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

  /** Resume des demandes ; null si credit-service ne repond pas (le profil reste affiche). */
  private readonly myCredits = toSignal(
    inject(CreditService).getMine().pipe(catchError(() => of(null as CreditRequest[] | null))),
    { initialValue: undefined },
  );

  protected readonly creditSummary = computed(() => {
    const list = this.myCredits();
    if (list === undefined) return { status: 'LOADING' as const };
    if (list === null) return { status: 'ERROR' as const };
    return {
      status: 'LOADED' as const,
      total: list.length,
      pending: list.filter((c) => c.status === 'EN_ATTENTE').length,
      accepted: list.filter((c) => c.status === 'ACCEPTEE').length,
      refused: list.filter((c) => c.status === 'REFUSEE').length,
    };
  });

  protected retry(): void {
    this.reload$.next();
  }
}
