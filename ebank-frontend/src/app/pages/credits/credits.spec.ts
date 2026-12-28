import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { CreditFilters, CreditRequest } from '../../core/models/credit.model';
import { CreditService } from '../../core/services/credit.service';
import { CustomerService } from '../../core/services/customer.service';
import { Credits, normalize } from './credits';

const req = (id: number, clientId: number, status: CreditRequest['status'] = 'EN_ATTENTE'): CreditRequest => ({
  id, reference: `CR-2026-01${40 + id}`, clientId, amount: 80000, durationMonths: 60, status,
  decisionReason: status === 'REFUSEE' ? 'Revenus insuffisants' : null, channel: 'ANGULAR',
  submittedAt: '2026-12-20T10:00:00Z', decidedAt: status === 'EN_ATTENTE' ? null : '2026-12-21T09:00:00Z',
});

function setup(decide: CreditService['decide'], params: Record<string, string> = {}) {
  let data = [req(1, 1), req(2, 2), req(3, 1, 'REFUSEE')];
  const getAll = vi.fn((f: CreditFilters) => of(data.filter((r) => !f.status || r.status === f.status)));
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(params) } } },
      {
        provide: CreditService,
        useValue: {
          getAll, decide,
          getStats: () => of({ pending: 2 }),
          simulate: () => of({ monthlyPayment: 1528.09 }),
        },
      },
      { provide: CustomerService, useValue: { getCustomers: () => of([{ id: 1, name: 'Hassan Bénali', email: '' }, { id: 2, name: 'Sanaa Idrissi', email: '' }]) } },
    ],
  });
  const fixture = TestBed.createComponent(Credits);
  fixture.detectChanges();
  const el: HTMLElement = fixture.nativeElement;
  const click = (selector: string, text?: string) => {
    const b = Array.from(el.querySelectorAll<HTMLElement>(selector)).find((e) => !text || e.textContent?.includes(text))!;
    b.click();
    fixture.detectChanges();
  };
  return { fixture, el, getAll, click, setData: (d: CreditRequest[]) => (data = d) };
}

describe('Conseiller, crédits', () => {
  it('filtre par statut (serveur) et par nom (liste chargée)', () => {
    const { fixture, el, getAll, click } = setup(vi.fn(), { status: 'EN_ATTENTE' });
    expect(getAll).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'EN_ATTENTE' }));
    expect(el.querySelectorAll('[data-testid="credit-row"]').length).toBe(2);
    expect(el.textContent).toContain('2 demandes en attente');

    const search = el.querySelector<HTMLInputElement>('input[type="search"]')!;
    search.value = 'benali';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.querySelectorAll('[data-testid="credit-row"]').length).toBe(1);

    click('.eb-chip', 'Toutes');
    expect(getAll).toHaveBeenLastCalledWith(expect.objectContaining({ status: null }));
    expect(el.querySelectorAll('[data-testid="credit-row"]').length).toBe(2);
  });

  it('motif obligatoire pour refuser', () => {
    const decide = vi.fn(() => of({ ...req(1, 1), status: 'REFUSEE' as const, decisionReason: 'Endettement trop élevé' }));
    const { fixture, el, click } = setup(decide);
    expect(el.textContent).toContain('Choisissez une demande dans la liste');
    click('.cr-rowbtn', 'CR-2026-0141');
    expect(el.textContent).toContain('environ 1\u00a0528 MAD par mois');
    click('.cr-choice', 'Refuser');
    click('[data-testid="save-decision"]');
    expect(decide).not.toHaveBeenCalled();
    expect(el.querySelector('[data-testid="reason-error"]')?.textContent).toContain('Indiquez le motif du refus : le client le verra.');

    const area = el.querySelector<HTMLTextAreaElement>('.cr-panel textarea')!;
    area.value = 'Endettement trop élevé';
    area.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    click('[data-testid="save-decision"]');
    expect(decide).toHaveBeenCalledWith(1, 'REFUSER', 'Endettement trop élevé');
    expect(el.textContent).toContain('Décision enregistrée');
  });

  it('409 : un autre conseiller a déjà traité la demande', () => {
    const decide = vi.fn(() => throwError(() => new HttpErrorResponse({ status: 409 })));
    const { el, click, setData } = setup(decide, { demande: '2' });
    expect(el.querySelector('.cr-panel h2')?.textContent).toContain('CR-2026-0142');
    click('.cr-choice', 'Accepter');
    click('[data-testid="save-decision"]');
    expect(decide).not.toHaveBeenCalled();
    expect(el.querySelector('[data-testid="reason-error"]')?.textContent).toContain('motif de l’acceptation');
    const area = el.querySelector<HTMLTextAreaElement>('.cr-panel textarea')!;
    area.value = 'Dossier complet';
    area.dispatchEvent(new Event('input'));
    setData([req(1, 1), { ...req(2, 2), status: 'ACCEPTEE' }]);
    click('[data-testid="save-decision"]');
    expect(el.querySelector('[data-testid="conflict"]')?.textContent).toContain('Un autre conseiller a déjà traité cette demande');
    expect(el.querySelector('[data-testid="decided"]')?.textContent).toContain('Acceptée');
    expect(el.querySelector('[data-testid="save-decision"]')).toBeNull();
  });

  it('normalise sans accents', () => {
    expect(normalize('  Bénali ')).toBe('benali');
  });
});
