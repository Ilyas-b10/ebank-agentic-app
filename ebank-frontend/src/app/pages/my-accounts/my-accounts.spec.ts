import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { MyAccount, MyAccounts as Data } from '../../core/models/my-account.model';
import { MyAccountsService } from '../../core/services/my-accounts.service';
import { MyAccounts } from './my-accounts';

const today = new Date();
const iso = (daysAgo: number, h = 10) =>
  new Date(today.getFullYear(), today.getMonth(), today.getDate() - daysAgo, h, 15).toISOString();

const current: MyAccount = {
  id: 'aaaa-4821', createdAt: null, balance: 24860.5, currency: 'MAD', type: 'CURRENT_ACCOUNT', customerId: 1,
  operations: [
    { id: 12, operationDate: iso(0), amount: 500, type: 'DEBIT', description: 'Retrait guichet' },
    { id: 11, operationDate: iso(0, 9), amount: 2000, type: 'DEBIT', description: 'Virement vers compte épargne ····7306' },
  ],
};
const saving: MyAccount = {
  id: 'bbbb-7306', createdAt: null, balance: 82400, currency: 'MAD', type: 'SAVING_ACCOUNT', customerId: 1,
  operations: [{ id: 13, operationDate: iso(0, 9), amount: 2000, type: 'CREDIT', description: 'Virement depuis compte courant ····4821' }],
};
const data: Data = { totalBalance: 107260.5, currency: 'MAD', count: 2, accounts: [{ ...current, operations: [] }, { ...saving, operations: [] }] };

function setup(service: Partial<MyAccountsService>) {
  TestBed.configureTestingModule({ providers: [provideRouter([]), { provide: MyAccountsService, useValue: service }] });
  const fixture = TestBed.createComponent(MyAccounts);
  fixture.detectChanges();
  return fixture;
}

describe('Mes comptes', () => {
  it('affiche le solde total, la variation du mois et les opérations du compte choisi', () => {
    const fixture = setup({
      getMine: () => of(data),
      getAccount: (id: string) => of(id === current.id ? current : saving),
    });
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-testid="total-balance"]')?.textContent?.replace(/\s/g, '')).toBe('107260,50');
    // -500 -2000 +2000 : les virements entre comptes s'annulent
    expect(el.querySelector('[data-testid="month-delta"]')?.textContent).toContain('−500,00');
    const rows = el.querySelectorAll('[data-testid="operations"] .eb-row');
    expect(rows.length).toBe(2);
    expect(el.querySelector('.eb-group-title')?.textContent).toContain('Aujourd');
    expect(rows[1].textContent).toContain('Virement');

    (rows[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    const drawer = el.querySelector('[role="dialog"]');
    expect(drawer?.textContent).toContain('Solde après');
    expect(drawer?.textContent).toContain('24\u00a0860,50');
  });

  it('état service indisponible avec Réessayer', () => {
    const fixture = setup({ getMine: () => throwError(() => new HttpErrorResponse({ status: 503 })) });
    expect(fixture.nativeElement.textContent).toContain('Service momentanément indisponible');
    expect(fixture.nativeElement.querySelector('.eb-state button')?.textContent).toContain('Réessayer');
  });

  it('filtre vide', () => {
    const fixture = setup({ getMine: () => of(data), getAccount: (id: string) => of(id === current.id ? current : saving) });
    const chips: HTMLButtonElement[] = Array.from(fixture.nativeElement.querySelectorAll('.eb-chip'));
    chips.find((c) => c.textContent?.includes('Entrées'))!.click();
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Aucune entrée sur ce compte');
  });
});
