import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { CREDIT_STATUS_LABELS, CreditStatus } from '../core/models/credit.model';

/** Statut d'une demande de credit : neutre en attente, vert accepte, rouge refuse. */
@Component({
  selector: 'eb-status-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span class="eb-badge" [class.eb-badge-success]="status() === 'ACCEPTEE'"
                   [class.eb-badge-danger]="status() === 'REFUSEE'">{{ label() }}</span>`,
})
export class EbStatusBadge {
  readonly status = input.required<CreditStatus>();
  protected readonly label = computed(() => CREDIT_STATUS_LABELS[this.status()]);
}
