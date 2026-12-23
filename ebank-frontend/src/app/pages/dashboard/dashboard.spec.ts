import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, Subject } from 'rxjs';
import { AnalyticsSummary, LiveOperation, LiveStatus } from '../../core/models/analytics.model';
import { CreditRequest } from '../../core/models/credit.model';
import { AnalyticsService } from '../../core/services/analytics.service';
import { CreditService } from '../../core/services/credit.service';
import { CustomerService } from '../../core/services/customer.service';
import { Dashboard, waitText } from './dashboard';

const now = Date.now();
const request = (id: number, daysAgo: number): CreditRequest => ({
  id, reference: `CR-2026-01${30 + id}`, clientId: id, amount: 100000 * id, durationMonths: 60, status: 'EN_ATTENTE',
  decisionReason: null, channel: id % 2 ? 'ANGULAR' : 'TELEGRAM', submittedAt: new Date(now - daysAgo * 86_400_000).toISOString(), decidedAt: null,
});

const summary: AnalyticsSummary = {
  from: new Date(now - 30 * 60_000).toISOString(), to: new Date(now).toISOString(), windowSize: 'PT1M', bucket: 'PT1M',
  totals: { count: 3, debit: { count: 1, total: 500 }, credit: { count: 2, total: 4000 }, deposits: { count: 0, total: 0 }, withdrawals: { count: 0, total: 0 }, transfersOut: { count: 0, total: 0 }, transfersIn: { count: 0, total: 0 } },
  net: 3500, activeAccounts: 2, categories: [], topAccounts: [],
  timeline: [
    { start: new Date(now - 120_000).toISOString(), count: 1, debitTotal: 500, creditTotal: 0 },
    { start: new Date(now - 60_000).toISOString(), count: 2, debitTotal: 0, creditTotal: 4000 },
  ],
};

function setup(status: LiveStatus) {
  const operations$ = new Subject<LiveOperation>();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      { provide: CreditService, useValue: { getAll: () => of([request(2, 1), request(1, 3)]), getStats: () => of({ from: null, to: null, pending: 2, accepted: 5, refused: 2, total: 9, decidedCount: 7, averageDecisionDelayHours: 38, averageDecisionDelay: '1,6 jour' }) } },
      { provide: CustomerService, useValue: { getCustomers: () => of([{ id: 1, name: 'Hassan Benali', email: '' }, { id: 2, name: 'Imane Chraibi', email: '' }]) } },
      { provide: AnalyticsService, useValue: { liveStatus: signal<LiveStatus>(status), operations$, getSummary: () => of(summary) } },
    ],
  });
  const fixture = TestBed.createComponent(Dashboard);
  fixture.detectChanges();
  return { fixture, el: fixture.nativeElement as HTMLElement, operations$ };
}

describe('Tableau de bord conseiller', () => {
  it('les demandes en attente dominent, la plus ancienne en premier', () => {
    const { el } = setup('live');
    expect(el.querySelector('[data-testid="pending-count"]')?.textContent?.trim()).toBe('2');
    expect(el.textContent).toContain('La plus ancienne attend depuis 3 jours');
    const rows = el.querySelectorAll('.db-row');
    expect(rows[0].textContent).toContain('Hassan Benali');
    expect(rows[0].querySelector('.eb-badge-accent')).not.toBeNull();
    expect(el.querySelector('[data-testid="stat-delay"]')?.textContent).toContain('1,6 jour');
  });

  it('En direct : barres par minute et dernière opération reçue', () => {
    const { fixture, el, operations$ } = setup('live');
    expect(el.querySelector('[data-testid="live-status"]')?.textContent).toContain('En direct');
    expect(el.querySelectorAll('.db-bar').length).toBe(2);
    operations$.next({ eventId: 'e1', accountId: 'aaaa-4821', type: 'CREDIT', category: 'DEPOSIT', amount: 1200, operationDate: new Date().toISOString() });
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="last-operation"]')?.textContent).toContain('Dépôt');
  });

  it('Flux interrompu : bandeau et actualisation', () => {
    const { el } = setup('offline');
    expect(el.querySelector('[data-testid="live-status"]')?.textContent).toContain('Flux interrompu');
    expect(el.querySelector('.db-banner')?.textContent).toContain('Le flux en direct est coupé');
  });

  it('attente lisible', () => {
    const t = new Date('2026-12-23T12:00:00Z');
    expect(waitText('2026-12-23T11:48:00Z', t)).toBe('Depuis 12 min');
    expect(waitText('2026-12-23T07:00:00Z', t)).toBe('Depuis 5 h');
    expect(waitText('2026-12-20T12:00:00Z', t)).toBe('Depuis 3 jours');
  });
});
