import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** Etoile a huit branches, contour commun du logo et du zellige. */
export const STAR_PATH =
  'M80 40 68.28 51.72V68.28H51.72L40 80 28.28 68.28H11.72V51.72L0 40 11.72 28.28V11.72H28.28L40 0 51.72 11.72H68.28V28.28Z';

/** Logo EBank : etoile bleue a coeur blanc. */
@Component({
  selector: 'eb-logo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true', style: 'display: inline-flex; flex: none; line-height: 0' },
  template: `
    <svg [attr.width]="size()" [attr.height]="size()" viewBox="0 0 80 80" focusable="false">
      <path fill="#2B3FD6" [attr.d]="star" />
      @if (hollow()) {
        <circle cx="40" cy="40" r="11" fill="#FFFFFF" />
      }
    </svg>
  `,
})
export class EbLogo {
  readonly size = input(32);
  /** false : etoile pleine (avatar de l'assistant). */
  readonly hollow = input(true);
  protected readonly star = STAR_PATH;
}

let uid = 0;

/**
 * Motif zellige (etoiles bleues, une etoile safran au centre) dans l'angle d'un panneau bleu.
 * Reserve au solde total, a la connexion et aux ecrans de succes.
 */
@Component({
  selector: 'eb-zellige',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true', class: 'eb-zellige' },
  template: `
    @if (compact()) {
      <svg width="240" height="176" viewBox="0 0 240 176" focusable="false">
        <defs>
          <pattern [attr.id]="id" width="60" height="60" patternUnits="userSpaceOnUse">
            <path fill="none" stroke="#8D9AF2" stroke-width="1" [attr.d]="star" transform="scale(0.75)" />
          </pattern>
        </defs>
        <g fill="#1F2FAE">
          <path [attr.d]="star" transform="translate(180 0) scale(0.75)" />
          <path [attr.d]="star" transform="translate(120 60) scale(0.75)" />
          <path [attr.d]="star" transform="translate(180 120) scale(0.75)" />
        </g>
        <g fill="#5566E6">
          <path [attr.d]="star" transform="translate(120 0) scale(0.75)" />
          <path [attr.d]="star" transform="translate(120 120) scale(0.75)" />
        </g>
        <path fill="#F2A922" [attr.d]="star" transform="translate(180 60) scale(0.75)" />
        <rect x="60" width="180" height="176" [attr.fill]="'url(#' + id + ')'" />
      </svg>
    } @else {
      <svg width="480" height="240" viewBox="0 0 480 240" focusable="false">
        <defs>
          <pattern [attr.id]="id" width="80" height="80" patternUnits="userSpaceOnUse">
            <path fill="none" stroke="#8D9AF2" stroke-width="1.25" [attr.d]="star" />
          </pattern>
        </defs>
        <g fill="#1F2FAE">
          <path [attr.d]="star" transform="translate(400 0)" />
          <path [attr.d]="star" transform="translate(320 80)" />
          <path [attr.d]="star" transform="translate(400 160)" />
          <path [attr.d]="star" transform="translate(240 0)" />
          <path [attr.d]="star" transform="translate(240 160)" />
        </g>
        <g fill="#5566E6">
          <path [attr.d]="star" transform="translate(320 0)" />
          <path [attr.d]="star" transform="translate(400 80)" />
          <path [attr.d]="star" transform="translate(320 160)" />
        </g>
        <path fill="#F2A922" [attr.d]="star" transform="translate(240 80)" />
        <rect x="160" width="320" height="240" [attr.fill]="'url(#' + id + ')'" />
      </svg>
    }
  `,
})
export class EbZellige {
  /** Version reduite (mobile, petits panneaux). */
  readonly compact = input(false);
  protected readonly star = STAR_PATH;
  protected readonly id = 'eb-zl-' + ++uid;
}
