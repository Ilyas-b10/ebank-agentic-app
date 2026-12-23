import { afterNextRender, ChangeDetectionStrategy, Component, DestroyRef, ElementRef, inject, input, output } from '@angular/core';
import { EbIcon } from './icon';

let uid = 0;

/**
 * Fenetre au-dessus de la page : tiroir a droite (detail) ou dialogue centre sur ordinateur,
 * feuille qui monte du bas sur mobile. Echap et clic sur le fond ferment ; le focus est rendu a l'element d'origine.
 */
@Component({
  selector: 'eb-overlay',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EbIcon],
  host: { class: 'eb-overlay', '(keydown.escape)': 'requestClose()' },
  template: `
    <button type="button" class="eb-backdrop" tabindex="-1" [attr.aria-label]="'Fermer'" (click)="requestClose()"></button>
    <div [class]="mode() === 'drawer' ? '' : 'eb-dialog-wrap'" [style.height]="mode() === 'drawer' ? null : '100%'">
      <section [class]="mode() === 'drawer' ? 'eb-drawer' : 'eb-dialog'" role="dialog" aria-modal="true"
               [attr.aria-labelledby]="titleId" tabindex="-1">
        <span class="eb-sheet-handle" aria-hidden="true"></span>
        <div style="display: flex; justify-content: space-between; align-items: center; gap: 16px">
          <h2 class="eb-h2" [id]="titleId">{{ title() }}</h2>
          @if (closable()) {
            <button type="button" class="eb-btn eb-btn-quiet eb-btn-icon" aria-label="Fermer" (click)="requestClose()">
              <eb-icon name="close" [stroke]="2" />
            </button>
          }
        </div>
        <ng-content />
      </section>
    </div>
  `,
})
export class EbOverlay {
  readonly title = input.required<string>();
  readonly mode = input<'drawer' | 'dialog'>('dialog');
  /** false pendant un envoi : ni Echap, ni le fond, ni la croix ne ferment. */
  readonly closable = input(true);
  readonly closed = output<void>();

  protected readonly titleId = 'eb-overlay-title-' + ++uid;
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  constructor() {
    const previous = document.activeElement as HTMLElement | null;
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>('[role="dialog"]')?.focus());
    inject(DestroyRef).onDestroy(() => previous?.focus?.());
  }

  protected requestClose(): void {
    if (this.closable()) this.closed.emit();
  }
}
