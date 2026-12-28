import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { CreditSimulation } from '../../core/models/credit.model';
import { CreditService } from '../../core/services/credit.service';
import { CreditSimulator, durationWords } from './credit-simulator';

function sim(amount: number, months: number): CreditSimulation {
  const r = 0.055 / 12;
  const m = Math.round(((amount * r) / (1 - Math.pow(1 + r, -months))) * 100) / 100;
  return { amount, durationMonths: months, annualRate: 5.5, monthlyPayment: m, totalRepaid: m * months, totalCost: m * months - amount };
}

describe('Simulateur', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  function setup() {
    const simulate = vi.fn((a: number, n: number) => of(sim(a, n)));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: CreditService, useValue: { getRules: () => of({ amountMax: 5_000_000, durationMin: 6, durationMax: 360 }), simulate } },
      ],
    });
    const fixture = TestBed.createComponent(CreditSimulator);
    fixture.detectChanges();
    vi.advanceTimersByTime(350);
    fixture.detectChanges();
    return { fixture, simulate };
  }

  it('affiche la mensualité, la part des intérêts et les durées voisines', () => {
    const { fixture, simulate } = setup();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-testid="monthly-payment"]')?.textContent?.replace(/\s/g, '')).toBe('2865,17');
    expect(el.textContent).toContain('14,6 %');
    // 60 mois : plus courte 36, plus longue 120
    expect(simulate.mock.calls.map((c) => c[1]).sort((a, b) => a - b)).toEqual([36, 60, 120]);
    expect(el.textContent).toContain('Plus courte');
    expect(el.textContent).toContain('10 ans');
  });

  it('erreur de saisie : résultat grisé et bouton désactivé', () => {
    const { fixture } = setup();
    const input: HTMLInputElement = fixture.nativeElement.querySelector('#sim-amount');
    input.value = '12,345';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Deux décimales au maximum.');
    expect(fixture.nativeElement.querySelector('.sim-monthly.is-stale')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('[data-testid="simulation-to-request"]').disabled).toBe(true);
  });

  it('durées en mots', () => {
    expect(durationWords(18)).toBe('1 an et 6 mois');
    expect(durationWords(6)).toBe('6 mois');
    expect(durationWords(360)).toBe('30 ans');
  });
});
