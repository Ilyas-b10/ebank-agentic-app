import { Component, computed, inject, input, linkedSignal, output, signal } from '@angular/core';
import { AccountType } from '../core/models/account.model';
import { MyAccount, shortAccountId } from '../core/models/my-account.model';
import { MyAccountsService } from '../core/services/my-accounts.service';
import { ACCOUNT_TYPE_LABELS } from '../core/utils/format';
import { toErrorMessage } from '../core/utils/http-error';
import { EbIcon } from '../ui/icon';
import { EbOverlay } from '../ui/overlay';

type Period = 'THIS_MONTH' | 'LAST_MONTH' | 'LAST_3_MONTHS' | 'CUSTOM';
type Phase = 'FORM' | 'LOADING' | 'DONE';

const PERIOD_LABELS: Record<Period, string> = {
  THIS_MONTH: 'Ce mois-ci',
  LAST_MONTH: 'Mois dernier',
  LAST_3_MONTHS: '3 derniers mois',
  CUSTOM: 'Dates précises',
};

/**
 * « Télécharger un relevé » (maquette Mes comptes) : choix du compte et de la periode, puis releve CSV
 * (GET /api/accounts/me/{id}/statement, bornes incluses). Le fichier passe par HttpClient (jeton ajoute par
 * l'intercepteur), puis est enregistre via un lien blob. Dialogue sur ordinateur, feuille sur mobile.
 */
@Component({
  selector: 'app-statement-dialog',
  imports: [EbOverlay, EbIcon],
  template: `
    <eb-overlay [title]="phase() === 'DONE' ? 'Relevé téléchargé' : 'Télécharger un relevé'" [closable]="phase() !== 'LOADING'"
                (closed)="closed.emit()">
      @if (phase() === 'DONE') {
        <div class="eb-stack-sm" role="status">
          <span class="eb-row-icon" style="background: var(--eb-green-bg); color: var(--eb-green)"><eb-icon name="check" [stroke]="2.5" /></span>
          <p class="m-0">Le fichier <strong class="eb-strong" style="word-break: break-all">{{ filename() }}</strong> est dans vos téléchargements.</p>
        </div>
        <button type="button" class="eb-btn eb-btn-primary" (click)="closed.emit()">Fermer</button>
      } @else {
        <fieldset class="eb-stack-sm m-0 p-0 border-0">
          <legend class="eb-label" style="padding: 0 0 8px; font-size: inherit">Compte</legend>
          <div class="eb-choice-grid">
            @for (a of accounts(); track a.id) {
              <button type="button" class="eb-choice" [attr.aria-pressed]="a.id === accountId()" [disabled]="phase() === 'LOADING'"
                      (click)="accountId.set(a.id)">
                <span class="eb-strong">{{ typeLabels[a.type] }}</span>
                <span class="eb-small eb-muted">{{ shortId(a.id) }}</span>
              </button>
            }
          </div>
        </fieldset>
        <fieldset class="eb-stack-sm m-0 p-0 border-0">
          <legend class="eb-label" style="padding: 0 0 8px; font-size: inherit">Période</legend>
          <div class="eb-chips" role="group" aria-label="Période">
            @for (p of periods; track p) {
              <button type="button" class="eb-chip" [attr.aria-pressed]="p === period()" [disabled]="phase() === 'LOADING'"
                      (click)="period.set(p)">{{ periodLabels[p] }}</button>
            }
          </div>
          @if (period() === 'CUSTOM') {
            <div class="eb-choice-grid" style="gap: 12px; padding-top: 8px">
              <label class="eb-stack-sm eb-small" style="gap: 4px; color: var(--eb-ink-2)">Du
                <input class="eb-field" type="date" [max]="customTo() || today" [value]="customFrom()"
                       (input)="customFrom.set($any($event.target).value)" [attr.aria-invalid]="!!periodError()"
                       aria-describedby="stmt-err" />
              </label>
              <label class="eb-stack-sm eb-small" style="gap: 4px; color: var(--eb-ink-2)">Au
                <input class="eb-field" type="date" [min]="customFrom()" [max]="today" [value]="customTo()"
                       (input)="customTo.set($any($event.target).value)" [attr.aria-invalid]="!!periodError()"
                       aria-describedby="stmt-err" />
              </label>
            </div>
            <p id="stmt-err" class="eb-error-text" role="alert">{{ periodError() }}</p>
          }
        </fieldset>
        @if (error()) {
          <div class="eb-alert eb-alert-danger" role="alert"><span>Le relevé n’a pas pu être téléchargé</span><span>{{ error() }}</span></div>
        }
        <button type="button" class="eb-btn eb-btn-primary" (click)="download()" [disabled]="!canDownload()">
          @if (phase() === 'LOADING') { <span class="eb-spinner" aria-hidden="true"></span>Préparation du relevé… }
          @else { <eb-icon name="download" [stroke]="2" />Télécharger le relevé CSV }
        </button>
      }
    </eb-overlay>
  `,
})
export class StatementDialog {
  private readonly service = inject(MyAccountsService);

  readonly accounts = input.required<MyAccount[]>();
  /** Compte propose par defaut (celui affiche a l'ecran). */
  readonly initialAccountId = input<string | null>(null);
  readonly closed = output<void>();

  protected readonly typeLabels = ACCOUNT_TYPE_LABELS;
  protected readonly shortId = shortAccountId;
  protected readonly periods: Period[] = ['THIS_MONTH', 'LAST_MONTH', 'LAST_3_MONTHS', 'CUSTOM'];
  protected readonly periodLabels = PERIOD_LABELS;
  protected readonly today = isoDate(new Date());

  protected readonly accountId = linkedSignal(() => this.initialAccountId() ?? this.accounts()[0]?.id ?? null);
  protected readonly period = signal<Period>('THIS_MONTH');
  protected readonly customFrom = signal('');
  protected readonly customTo = signal('');
  protected readonly phase = signal<Phase>('FORM');
  protected readonly error = signal<string | null>(null);
  protected readonly filename = signal('');

  protected readonly periodError = computed(() => {
    if (this.period() !== 'CUSTOM') return null;
    if (!this.customFrom() || !this.customTo()) return 'Choisissez une date de début et une date de fin.';
    if (this.customFrom() > this.customTo()) return 'La date de début doit précéder la date de fin.';
    if (this.customTo() > this.today) return 'La date de fin ne peut pas être dans le futur.';
    return null;
  });

  protected readonly canDownload = computed(() => !!this.accountId() && !this.periodError() && this.phase() === 'FORM');

  protected download(): void {
    const id = this.accountId();
    const account = this.accounts().find((a) => a.id === id);
    if (!account || !this.canDownload()) return;
    const { from, to } = periodBounds(this.period(), new Date(), this.customFrom(), this.customTo());
    this.phase.set('LOADING');
    this.error.set(null);
    this.service.statement(account.id, from, to).subscribe({
      next: (blob) => {
        const name = statementFilename(account.id, account.type, from, to);
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = name;
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
        this.filename.set(name);
        this.phase.set('DONE');
      },
      error: (err) => {
        this.error.set(toErrorMessage(err));
        this.phase.set('FORM');
      },
    });
  }
}

/** Bornes ISO (yyyy-MM-dd, incluses) d'une periode du releve. */
export function periodBounds(period: Period, now: Date, customFrom = '', customTo = ''): { from: string; to: string } {
  const today = isoDate(now);
  switch (period) {
    case 'THIS_MONTH':
      return { from: isoDate(new Date(now.getFullYear(), now.getMonth(), 1)), to: today };
    case 'LAST_MONTH':
      return {
        from: isoDate(new Date(now.getFullYear(), now.getMonth() - 1, 1)),
        to: isoDate(new Date(now.getFullYear(), now.getMonth(), 0)),
      };
    case 'LAST_3_MONTHS':
      return { from: isoDate(new Date(now.getFullYear(), now.getMonth() - 3, now.getDate() + 1)), to: today };
    case 'CUSTOM':
      return { from: customFrom, to: customTo };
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

/** Date locale (et non UTC) au format yyyy-MM-dd. */
function isoDate(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}
