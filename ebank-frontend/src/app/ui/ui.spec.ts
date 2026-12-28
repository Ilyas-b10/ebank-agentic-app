import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { EbAmount } from './amount';
import { ChipOption, EbChipGroup } from './chip-group';
import { EbStateMessage } from './state-message';

@Component({
  imports: [EbChipGroup, EbAmount, EbStateMessage],
  template: `
    <eb-chip-group label="Filtre" [options]="options" [(value)]="value" />
    <eb-amount [value]="107260.5" currency="MAD" />
    <eb-state-message kind="error" title="Service indisponible" actionLabel="Réessayer" (action)="retried = true" />
  `,
})
class Host {
  options: ChipOption<string>[] = [
    { value: 'ALL', label: 'Toutes' },
    { value: 'CREDIT', label: 'Entrées' },
  ];
  value = signal('ALL');
  retried = false;
}

describe('composants partagés', () => {
  it('puces : une seule active, le clic change la valeur', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const chips: HTMLButtonElement[] = Array.from(fixture.nativeElement.querySelectorAll('.eb-chip'));
    expect(chips.map((c) => c.getAttribute('aria-pressed'))).toEqual(['true', 'false']);
    chips[1].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('CREDIT');
    expect(chips[1].getAttribute('aria-pressed')).toBe('true');
  });

  it('montant : partie entière et décimales séparées', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement.querySelector('eb-amount');
    expect(el.textContent?.replace(/\s/g, '')).toBe('107260,50MAD');
    expect(el.querySelector('.eb-amount-dec')?.textContent?.trim().startsWith(',50')).toBe(true);
  });

  it('état erreur : rôle alert et action', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const state: HTMLElement = fixture.nativeElement.querySelector('.eb-state');
    expect(state.getAttribute('role')).toBe('alert');
    state.querySelector('button')!.click();
    expect(fixture.componentInstance.retried).toBe(true);
  });
});
