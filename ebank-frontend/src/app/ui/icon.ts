import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** Icones au trait de la maquette (grille 24, trait 1,75 ou 2). */
const ICONS = {
  home: ['M3 10.5 12 3l9 7.5V21h-6v-6H9v6H3z'],
  wallet: ['M3 7h15a3 3 0 0 1 3 3v7a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3zM3 7a3 3 0 0 1 3-3h11M16.5 13.5h.01'],
  transfer: ['M4 8h16l-4-4M20 16H4l4 4'],
  credit: ['M4 7h9M17 7h3M4 17h3M11 17h9', 'M17 7a2 2 0 1 1-4 0a2 2 0 1 1 4 0', 'M11 17a2 2 0 1 1-4 0a2 2 0 1 1 4 0'],
  chat: ['M20 12a8 8 0 0 1-11.6 7.1L4 20l1-4.2A8 8 0 1 1 20 12z'],
  dashboard: ['M4 4h7v9H4zM13 4h7v5h-7zM13 11h7v9h-7zM4 15h7v5H4z'],
  users: [
    'M12.5 8a3.5 3.5 0 1 1-7 0a3.5 3.5 0 1 1 7 0',
    'M3 20c.5-3.5 3-5.5 6-5.5s5.5 2 6 5.5M16 4.5a3.5 3.5 0 0 1 0 7M18 14.5c1.7.6 2.8 2.4 3 5.5',
  ],
  document: ['M7 3h7l5 5v13H7zM14 3v5h5M10 13h6M10 17h6'],
  file: ['M7 3h7l5 5v13H7zM14 3v5h5'],
  download: ['M12 4v11m0 0-4-4m4 4 4-4M5 20h14'],
  deposit: ['M12 4v10m0 0-4-4m4 4 4-4M5 20h14'],
  withdraw: ['M12 14V4m0 0-4 4m4-4 4 4M5 20h14'],
  close: ['M6 6l12 12M18 6 6 18'],
  search: ['M17.5 11a6.5 6.5 0 1 1-13 0a6.5 6.5 0 1 1 13 0', 'm16 16 4 4'],
  check: ['m5 12.5 4.5 4.5L19 7.5'],
  'arrow-down': ['M12 5v14m0 0-5-5m5 5 5-5'],
  trend: ['M4 16l6-6 4 4 6-6M14 8h6v6'],
  'trend-down': ['M4 8l6 6 4-4 6 6M14 16h6v-6'],
  plus: ['M12 5v14M5 12h14'],
  send: ['M5 12h14M13 6l6 6-6 6'],
  clock: ['M20 12a8 8 0 1 1-16 0a8 8 0 1 1 16 0', 'M12 8v4l3 2'],
  'empty-list': ['M4 5h16v14H4zM4 10h16M9 15h6'],
  alert: ['M20 12a8 8 0 1 1-16 0a8 8 0 1 1 16 0', 'M12 8v5M12 16h.01'],
  refresh: ['M20 11a8 8 0 1 0-2.3 5.7M20 4v7h-7'],
  logout: ['M15 4h4v16h-4M10 8l-4 4 4 4M6 12h10'],
} as const;

export type IconName = keyof typeof ICONS;

@Component({
  selector: 'eb-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true', style: 'display: inline-flex; flex: none; line-height: 0' },
  template: `
    <svg [attr.width]="size()" [attr.height]="size()" viewBox="0 0 24 24" fill="none" stroke="currentColor"
         [attr.stroke-width]="stroke()" stroke-linecap="round" stroke-linejoin="round" focusable="false">
      @for (d of paths(); track $index) {
        <path [attr.d]="d" />
      }
    </svg>
  `,
})
export class EbIcon {
  readonly name = input.required<IconName>();
  readonly size = input(20);
  readonly stroke = input(1.75);
  protected readonly paths = computed(() => ICONS[this.name()]);
}
