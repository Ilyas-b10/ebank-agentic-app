import { DatePipe } from '@angular/common';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { TelegramLinkCode, TelegramLinkService, TelegramLinkStatus } from '../core/services/telegram-link.service';
import { toErrorMessage } from '../core/utils/http-error';

/**
 * Espace client : liaison du compte Telegram. Le client genere un code a usage unique (10 min) et l'envoie au bot
 * avec /lier CODE ; le bot transmet le code et le chatId Telegram a credit-service, qui enregistre la liaison.
 */
@Component({
  selector: 'app-telegram-link-card',
  imports: [DatePipe],
  template: `
    <div class="card h-100 fade-up" style="--i: 3">
      <div class="card-body p-4 d-flex flex-column">
        <div class="d-flex align-items-center justify-content-between mb-3">
          <h2 class="h6 fw-bold mb-0"><i class="bi bi-telegram text-primary me-2"></i>Telegram</h2>
          @if (status(); as s) {
            <span class="badge rounded-pill" data-testid="telegram-status"
                  [class]="s.linked ? 'bg-success-subtle text-success-emphasis' : 'bg-body-secondary text-body'">
              {{ s.linked ? 'Relié' : 'Non relié' }}
            </span>
          }
        </div>

        @if (error()) {
          <div class="alert alert-danger small py-2" role="alert">{{ error() }}</div>
        }

        @if (status() === null && !error()) {
          <p class="placeholder-wave mb-0"><span class="placeholder col-8"></span></p>
        } @else if (status()?.linked) {
          <p class="text-body-secondary mb-3">
            Votre compte Telegram est relié depuis le {{ status()!.linkedAt | date: 'dd/MM/yyyy à HH:mm' }}.
            Vous pouvez déposer une demande de crédit en écrivant au bot EBank.
          </p>
          <div class="mt-auto">
            <button type="button" class="btn btn-outline-danger rounded-pill px-4" (click)="unlink()" [disabled]="busy()">
              <i class="bi bi-link-45deg me-1"></i>Délier
            </button>
          </div>
        } @else {
          @if (code(); as c) {
            @if (remaining() > 0) {
              <p class="small text-body-secondary mb-2">Envoyez ce message au bot EBank sur Telegram :</p>
              <div class="credit-reference mb-2 fs-5" data-testid="telegram-command">/lier {{ c.code }}</div>
              <p class="small text-body-secondary mb-3">
                Code à usage unique, valable encore <strong>{{ remainingLabel() }}</strong>. Une fois le message envoyé,
                cliquez sur « J'ai envoyé le code ».
              </p>
              <div class="d-flex flex-wrap gap-2 mt-auto">
                <button type="button" class="btn btn-primary rounded-pill px-4" (click)="refresh()" [disabled]="busy()">
                  <i class="bi bi-check2-circle me-1"></i>J'ai envoyé le code
                </button>
                <button type="button" class="btn btn-outline-secondary rounded-pill px-4" (click)="generate()" [disabled]="busy()">
                  Nouveau code
                </button>
              </div>
            } @else {
              <p class="text-body-secondary mb-3">Le code a expiré sans être utilisé.</p>
              <div class="mt-auto">
                <button type="button" class="btn btn-primary rounded-pill px-4" (click)="generate()" [disabled]="busy()">
                  <i class="bi bi-key me-1"></i>Générer un nouveau code
                </button>
              </div>
            }
          } @else {
            <p class="text-body-secondary mb-3">
              Reliez votre compte Telegram pour déposer une demande de crédit en discutant avec le bot EBank.
            </p>
            <div class="mt-auto">
              <button type="button" class="btn btn-primary rounded-pill px-4" (click)="generate()" [disabled]="busy()">
                <i class="bi bi-key me-1"></i>Générer un code
              </button>
            </div>
          }
        }
      </div>
    </div>
  `,
})
export class TelegramLinkCard {
  private readonly api = inject(TelegramLinkService);

  protected readonly status = signal<TelegramLinkStatus | null>(null);
  protected readonly code = signal<TelegramLinkCode | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  private readonly expiresAtMs = signal(0);
  private readonly now = signal(Date.now());

  protected readonly remaining = computed(() => Math.max(0, Math.round((this.expiresAtMs() - this.now()) / 1000)));
  protected readonly remainingLabel = computed(() => {
    const s = this.remaining();
    return `${Math.floor(s / 60)} min ${String(s % 60).padStart(2, '0')} s`;
  });

  constructor() {
    const timer = setInterval(() => this.now.set(Date.now()), 1000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
    this.refresh();
  }

  protected refresh(): void {
    this.error.set(null);
    this.api.getStatus().subscribe({
      next: (s) => {
        this.status.set(s);
        if (s.linked) this.code.set(null);
      },
      error: (e) => this.error.set(toErrorMessage(e)),
    });
  }

  protected generate(): void {
    this.busy.set(true);
    this.error.set(null);
    this.api.newCode().subscribe({
      next: (c) => {
        // Compte a rebours a partir de la duree de validite (insensible au decalage d'horloge client / serveur).
        this.expiresAtMs.set(Date.now() + c.ttlSeconds * 1000);
        this.code.set(c);
        this.busy.set(false);
      },
      error: (e) => {
        this.error.set(toErrorMessage(e));
        this.busy.set(false);
      },
    });
  }

  protected unlink(): void {
    this.busy.set(true);
    this.api.unlink().subscribe({
      next: () => {
        this.busy.set(false);
        this.code.set(null);
        this.refresh();
      },
      error: (e) => {
        this.error.set(toErrorMessage(e));
        this.busy.set(false);
      },
    });
  }
}
