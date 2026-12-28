import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { EbIcon, IconName } from './icon';

export type StateKind = 'empty' | 'error' | 'unavailable';

/**
 * Etats « liste vide », « erreur » et « service indisponible » de la planche Composants et états :
 * une icone, un titre, une phrase, et au plus une action.
 */
@Component({
  selector: 'eb-state-message',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [EbIcon],
  template: `
    <div class="eb-state" [attr.role]="kind() === 'empty' ? null : 'alert'">
      <span class="eb-state-icon" [class.is-error]="kind() !== 'empty'"><eb-icon [name]="iconName()" [size]="24" /></span>
      <p class="eb-state-title">{{ title() }}</p>
      @if (text()) {
        <p class="eb-muted">{{ text() }}</p>
      }
      @if (actionLabel()) {
        <button type="button" class="eb-btn eb-btn-secondary eb-btn-sm" style="margin-top: 8px" (click)="action.emit()">
          @if (kind() !== 'empty') { <eb-icon name="refresh" /> }
          {{ actionLabel() }}
        </button>
      }
    </div>
  `,
})
export class EbStateMessage {
  readonly kind = input<StateKind>('empty');
  readonly title = input.required<string>();
  readonly text = input<string | null>('');
  readonly icon = input<IconName | null>(null);
  readonly actionLabel = input<string | null>(null);
  readonly action = output<void>();

  protected readonly iconName = computed<IconName>(
    () => this.icon() ?? (this.kind() === 'empty' ? 'empty-list' : 'alert'),
  );
}
