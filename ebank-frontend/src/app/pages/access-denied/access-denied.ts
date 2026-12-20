import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';

/** Affichee quand le role de l'utilisateur ne permet pas d'ouvrir la page demandee. */
@Component({
  selector: 'app-access-denied',
  imports: [RouterLink],
  template: `
    <div class="card fade-up mx-auto" style="max-width: 560px">
      <div class="card-body p-5 text-center">
        <span class="display-5 text-warning"><i class="bi bi-shield-lock-fill"></i></span>
        <h1 class="h4 fw-bold mt-3">Accès refusé</h1>
        <p class="text-body-secondary">
          Votre compte <strong>{{ auth.username() }}</strong> n'a pas les droits nécessaires pour ouvrir cette page.
        </p>
        @if (auth.isAdvisor() || auth.isClient()) {
          <a class="btn btn-primary rounded-pill px-4" [routerLink]="auth.homePath()">
            <i class="bi bi-house-door me-2"></i>Retour à mon accueil
          </a>
        } @else {
          <button type="button" class="btn btn-outline-secondary rounded-pill px-4" (click)="auth.logout()">
            <i class="bi bi-box-arrow-right me-2"></i>Se déconnecter
          </button>
        }
      </div>
    </div>
  `,
})
export class AccessDenied {
  protected readonly auth = inject(AuthService);
}
