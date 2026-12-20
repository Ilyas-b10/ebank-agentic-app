import { DatePipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, startWith, switchMap } from 'rxjs';
import {
  CREDIT_CHANNEL_ICONS,
  CREDIT_CHANNEL_LABELS,
  CREDIT_STATUS_CLASSES,
  CREDIT_STATUS_ICONS,
  CREDIT_STATUS_LABELS,
  CreditRequest,
  formatDuration,
} from '../../core/models/credit.model';
import { LoadState } from '../../core/models/state.model';
import { CreditService } from '../../core/services/credit.service';
import { formatMoney } from '../../core/utils/format';
import { toErrorMessage } from '../../core/utils/http-error';
import { ErrorAlert } from '../../shared/error-alert';
import { Skeleton } from '../../shared/skeleton';

/** Espace client : ses demandes de credit (tous canaux), resolues par le serveur a partir du jeton. */
@Component({
  selector: 'app-my-credits',
  imports: [RouterLink, DatePipe, Skeleton, ErrorAlert],
  templateUrl: './my-credits.html',
})
export class MyCredits {
  private readonly credits = inject(CreditService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  protected readonly state = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.credits.getMine().pipe(
          map((data): LoadState<CreditRequest[]> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) =>
            of<LoadState<CreditRequest[]>>({ status: 'ERROR', data: null, errorMessage: toErrorMessage(err) }),
          ),
          startWith<LoadState<CreditRequest[]>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  protected readonly statusLabels = CREDIT_STATUS_LABELS;
  protected readonly statusClasses = CREDIT_STATUS_CLASSES;
  protected readonly statusIcons = CREDIT_STATUS_ICONS;
  protected readonly channelLabels = CREDIT_CHANNEL_LABELS;
  protected readonly channelIcons = CREDIT_CHANNEL_ICONS;
  protected readonly formatMoney = formatMoney;
  protected readonly formatDuration = formatDuration;

  protected retry(): void {
    this.reload$.next();
  }
}
