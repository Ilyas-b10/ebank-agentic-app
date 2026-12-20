import { Component, input, output } from '@angular/core';

@Component({
  selector: 'app-error-alert',
  template: `
    <div class="alert error-card d-flex gap-3 align-items-start fade-up" role="alert">
      <span class="error-icon"><i class="bi bi-exclamation-triangle-fill"></i></span>
      <div class="flex-grow-1">
        <h2 class="h6 fw-bold mb-1">{{ title() }}</h2>
        <p class="mb-3 small">{{ message() }}</p>
        <button type="button" class="btn btn-sm btn-danger rounded-pill px-3" (click)="retry.emit()">
          <i class="bi bi-arrow-clockwise me-1"></i>Réessayer
        </button>
      </div>
    </div>
  `,
})
export class ErrorAlert {
  readonly title = input('Une erreur est survenue');
  readonly message = input<string | null>('');
  readonly retry = output<void>();
}
