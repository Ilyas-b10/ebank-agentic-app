import { Component, computed, inject, input, signal } from '@angular/core';
import { AccountType } from '../core/models/account.model';
import { MyAccountsService } from '../core/services/my-accounts.service';
import { toErrorMessage } from '../core/utils/http-error';

/**
 * Telechargement du releve CSV d'un compte du client (GET /api/accounts/me/{id}/statement), filtrable par dates.
 * Le fichier passe par HttpClient (le jeton est ajoute par l'intercepteur), puis est enregistre via un lien blob.
 */
@Component({
  selector: 'app-statement-download',
  template: `
    <form class="statement-box rounded-3 border p-3" (submit)="$event.preventDefault(); download()" novalidate>
      <div class="d-flex align-items-center gap-2 mb-2">
        <i class="bi bi-filetype-csv text-primary"></i>
        <span class="fw-semibold small">Relevé CSV</span>
        <span class="small text-body-secondary">(dates facultatives, incluses)</span>
      </div>
      <div class="row g-2 align-items-end">
        <div class="col-sm-4">
          <label class="form-label small mb-1" for="stmt-from">Du</label>
          <input id="stmt-from" type="date" class="form-control form-control-sm" [max]="to() || today"
                 [value]="from()" (input)="from.set($any($event.target).value)" [class.is-invalid]="periodError()" />
        </div>
        <div class="col-sm-4">
          <label class="form-label small mb-1" for="stmt-to">Au</label>
          <input id="stmt-to" type="date" class="form-control form-control-sm" [min]="from()" [max]="today"
                 [value]="to()" (input)="to.set($any($event.target).value)" [class.is-invalid]="periodError()" />
        </div>
        <div class="col-sm-4 d-grid">
          <button type="submit" class="btn btn-sm btn-outline-primary rounded-pill" [disabled]="busy() || !!periodError()">
            @if (busy()) {
              <span class="spinner-border spinner-border-sm me-1" aria-hidden="true"></span>
            } @else {
              <i class="bi bi-download me-1"></i>
            }
            Télécharger
          </button>
        </div>
      </div>
      @if (periodError()) {
        <div class="small text-danger mt-2">{{ periodError() }}</div>
      }
      @if (error()) {
        <div class="small text-danger mt-2" role="alert">{{ error() }}</div>
      }
    </form>
  `,
})
export class StatementDownload {
  private readonly service = inject(MyAccountsService);

  readonly accountId = input.required<string>();
  readonly accountType = input<AccountType>('CURRENT_ACCOUNT');

  protected readonly today = new Date().toISOString().slice(0, 10);
  protected readonly from = signal('');
  protected readonly to = signal('');
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly periodError = computed(() =>
    this.from() && this.to() && this.from() > this.to() ? 'La date de début doit précéder la date de fin.' : null,
  );

  protected download(): void {
    if (this.busy() || this.periodError()) return;
    this.busy.set(true);
    this.error.set(null);
    const from = this.from() || null;
    const to = this.to() || null;
    this.service.statement(this.accountId(), from, to).subscribe({
      next: (blob) => {
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = statementFilename(this.accountId(), this.accountType(), from, to);
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
        this.busy.set(false);
      },
      error: (err) => {
        this.error.set(toErrorMessage(err));
        this.busy.set(false);
      },
    });
  }
}

/** Meme nom que celui propose par le serveur (Content-Disposition n'est pas expose par le CORS de la gateway). */
export function statementFilename(id: string, type: AccountType, from: string | null, to: string | null): string {
  const compact = id.replace(/-/g, '');
  return (
    `releve-${type === 'SAVING_ACCOUNT' ? 'epargne' : 'courant'}-${compact.slice(-4)}` +
    (from ? `-du-${from}` : '') +
    (to ? `-au-${to}` : '') +
    '.csv'
  );
}
