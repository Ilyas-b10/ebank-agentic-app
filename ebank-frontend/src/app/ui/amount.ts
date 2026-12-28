import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { splitAmount } from '../core/utils/amount';

/** Grand montant de la maquette : partie entiere en 60 px, decimales et devise en 30 px. */
@Component({
  selector: 'eb-amount',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'eb-amount-xxl', style: 'display: block' },
  template: `{{ parts().int }}<span class="eb-amount-dec">{{ parts().dec }}@if (currency()) {&nbsp;{{ currency() }}}</span>`,
})
export class EbAmount {
  readonly value = input.required<number>();
  readonly currency = input<string>('');
  protected readonly parts = computed(() => splitAmount(this.value()));
}
