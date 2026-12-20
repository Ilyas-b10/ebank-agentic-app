import { computed, Injectable, signal } from '@angular/core';

/** Nombre de requetes HTTP en cours (alimente par loadingInterceptor). */
@Injectable({ providedIn: 'root' })
export class LoadingService {
  private readonly _pending = signal(0);
  readonly pending = this._pending.asReadonly();
  readonly isLoading = computed(() => this._pending() > 0);

  start(): void {
    this._pending.update((n) => n + 1);
  }

  stop(): void {
    this._pending.update((n) => Math.max(0, n - 1));
  }
}
