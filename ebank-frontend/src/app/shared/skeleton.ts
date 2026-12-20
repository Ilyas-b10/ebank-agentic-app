import { Component, computed, input } from '@angular/core';

/** Squelettes de chargement (classes placeholder de Bootstrap + effet shimmer). */
@Component({
  selector: 'app-skeleton',
  template: `
    @switch (variant()) {
      @case ('stats') {
        <div class="row g-3 g-lg-4">
          @for (i of items(); track i) {
            <div class="col-6 col-xl-3">
              <div class="card skeleton-card">
                <div class="card-body p-4 placeholder-wave">
                  <span class="placeholder skel-icon"></span>
                  <span class="placeholder col-5 d-block mt-3"></span>
                  <span class="placeholder placeholder-lg col-8 d-block mt-2"></span>
                </div>
              </div>
            </div>
          }
        </div>
      }
      @case ('table') {
        <div class="card skeleton-card">
          <div class="card-body p-4 placeholder-wave">
            <span class="placeholder placeholder-lg col-3 d-block mb-4"></span>
            @for (i of items(); track i) {
              <div class="d-flex align-items-center gap-3 py-2">
                <span class="placeholder skel-avatar"></span>
                <span class="placeholder col-3"></span>
                <span class="placeholder col-4 ms-auto"></span>
              </div>
            }
          </div>
        </div>
      }
      @case ('chart') {
        <div class="card skeleton-card h-100">
          <div class="card-body p-4 placeholder-wave">
            <span class="placeholder col-4 d-block mb-4"></span>
            <div class="d-flex align-items-end gap-4 skel-chart">
              <span class="placeholder flex-fill" style="height: 55%"></span>
              <span class="placeholder flex-fill" style="height: 90%"></span>
            </div>
          </div>
        </div>
      }
      @default {
        <div class="card skeleton-card h-100">
          <div class="card-body p-4 placeholder-wave">
            @for (i of items(); track i) {
              <span class="placeholder col-12 d-block mb-3"></span>
            }
          </div>
        </div>
      }
    }
  `,
})
export class Skeleton {
  readonly variant = input<'stats' | 'table' | 'chart' | 'lines'>('lines');
  readonly count = input(4);
  protected readonly items = computed(() => Array.from({ length: this.count() }, (_, i) => i));
}
