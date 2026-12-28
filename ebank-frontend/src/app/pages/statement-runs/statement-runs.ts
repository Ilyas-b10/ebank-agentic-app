import { Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, startWith, switchMap } from 'rxjs';
import { LoadState } from '../../core/models/state.model';
import { monthLabel, previousMonth, StatementRun } from '../../core/models/statement.model';
import { StatementService } from '../../core/services/statement.service';
import { isServiceUnavailable, toErrorMessage } from '../../core/utils/http-error';
import { EbIcon } from '../../ui/icon';
import { EbStateMessage } from '../../ui/state-message';

/** Conseiller : lancement du job Spring Batch des releves mensuels et historique de ses executions. */
@Component({
  selector: 'app-statement-runs',
  imports: [RouterLink, EbIcon, EbStateMessage],
  templateUrl: './statement-runs.html',
})
export class StatementRuns {
  private readonly service = inject(StatementService);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  protected readonly label = monthLabel;
  protected readonly maxMonth = previousMonth();
  protected readonly month = signal(this.maxMonth);
  protected readonly running = signal(false);
  protected readonly result = signal<StatementRun | null>(null);
  protected readonly error = signal<string | null>(null);

  protected readonly history = toSignal(
    this.reload$.pipe(
      switchMap(() =>
        this.service.getRuns().pipe(
          map((data): LoadState<StatementRun[]> => ({ status: 'LOADED', data, errorMessage: null })),
          catchError((err) =>
            of<LoadState<StatementRun[]>>({
              status: 'ERROR', data: null, errorMessage: toErrorMessage(err), unavailable: isServiceUnavailable(err),
            }),
          ),
          startWith<LoadState<StatementRun[]>>({ status: 'LOADING', data: null, errorMessage: null }),
        ),
      ),
    ),
    { requireSync: true },
  );

  protected launch(): void {
    if (this.running() || !this.month()) return;
    this.running.set(true);
    this.result.set(null);
    this.error.set(null);
    this.service.run(this.month()).subscribe({
      next: (run) => {
        this.running.set(false);
        this.result.set(run);
        this.reload$.next();
      },
      error: (err) => {
        this.running.set(false);
        this.error.set(toErrorMessage(err));
        this.reload$.next();
      },
    });
  }

  protected resultText(run: StatementRun): string {
    if (!run.read) return 'Aucun compte n’a enregistré d’opération ce mois-là.';
    return `${plural(run.created, 'relevé créé', 'relevés créés')}, ${plural(run.existing, 'relevé existait déjà', 'relevés existaient déjà')}.`;
  }

  protected date(iso: string | null): string {
    return iso ? new Intl.DateTimeFormat('fr-FR', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(iso)) : '—';
  }

  protected retry(): void {
    this.reload$.next();
  }
}

function plural(n: number, one: string, many: string): string {
  return `${n} ${n > 1 ? many : one}`;
}
