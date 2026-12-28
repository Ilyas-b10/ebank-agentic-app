import { ChangeDetectionStrategy, Component, input, model } from '@angular/core';

export interface ChipOption<T> {
  value: T;
  label: string;
}

/** Groupe de puces de filtre : une seule active, en bleu (aria-pressed). */
@Component({
  selector: 'eb-chip-group',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="eb-chips" role="group" [attr.aria-label]="label()">
      @for (o of options(); track o.value) {
        <button type="button" class="eb-chip" [attr.aria-pressed]="o.value === value()" [disabled]="disabled()"
                (click)="value.set(o.value)">{{ o.label }}</button>
      }
    </div>
  `,
})
export class EbChipGroup<T> {
  readonly options = input.required<ChipOption<T>[]>();
  readonly label = input.required<string>();
  readonly disabled = input(false);
  readonly value = model.required<T>();
}
