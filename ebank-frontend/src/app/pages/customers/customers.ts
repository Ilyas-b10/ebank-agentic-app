import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, startWith, switchMap } from 'rxjs';
import { Customer } from '../../core/models/customer.model';
import { LoadState } from '../../core/models/state.model';
import { CustomerService } from '../../core/services/customer.service';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';

/** Liste des clients : etat gere par signals (toSignal + computed). */
@Component({
  selector: 'app-customers',
  imports: [RouterLink, Skeleton, ErrorAlert],
  templateUrl: './customers.html',
})
export class Customers {
  private readonly customerService = inject(CustomerService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  protected readonly search = signal('');

  protected readonly state = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.customerService.getCustomers().pipe(
          map((data): LoadState<Customer[]> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) => of<LoadState<Customer[]>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) })),
          startWith<LoadState<Customer[]>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  protected readonly filtered = computed(() => {
    const term = this.search().trim().toLowerCase();
    const customers = this.state().data ?? [];
    return term
      ? customers.filter((c) => c.name.toLowerCase().includes(term) || c.email.toLowerCase().includes(term))
      : customers;
  });

  protected retry(): void {
    this.reload$.next();
  }
}
