import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { MyAccounts } from '../../core/models/my-account.model';
import { MyAccountsService } from '../../core/services/my-accounts.service';
import { MyTransfer } from './my-transfer';

const data: MyAccounts = {
  totalBalance: 107260.5, currency: 'MAD', count: 2,
  accounts: [
    { id: 'aaaa-4821', createdAt: null, balance: 24860.5, currency: 'MAD', type: 'CURRENT_ACCOUNT', customerId: 1, operations: [] },
    { id: 'bbbb-7306', createdAt: null, balance: 82400, currency: 'MAD', type: 'SAVING_ACCOUNT', customerId: 1, operations: [] },
  ],
};

function setup() {
  const transfer = vi.fn(() =>
    of({ status: 'SUCCESS', sourceAccountId: 'aaaa-4821', destinationAccountId: 'bbbb-7306', amount: 2000, currency: 'MAD', sourceBalance: 22860.5, destinationBalance: 84400 }),
  );
  TestBed.configureTestingModule({
    providers: [provideRouter([]), { provide: MyAccountsService, useValue: { getMine: () => of(data), transfer } }],
  });
  const fixture = TestBed.createComponent(MyTransfer);
  fixture.detectChanges();
  return { fixture, transfer, el: fixture.nativeElement as HTMLElement };
}

function type(fixture: { detectChanges(): void }, el: HTMLElement, selector: string, value: string) {
  const input = el.querySelector(selector) as HTMLInputElement;
  input.value = value;
  input.dispatchEvent(new Event('input'));
  fixture.detectChanges();
}

const balances = (el: HTMLElement) =>
  Array.from(el.querySelectorAll('[data-testid="balance-after"] .eb-amount-xl')).map((n) => n.textContent?.replace(/\s/g, ''));

describe('Virement', () => {
  it('met à jour les soldes après virement pendant la saisie', () => {
    const { fixture, el } = setup();
    expect(balances(el)).toEqual(['24860,50', '82400,00']);
    type(fixture, el, '#tr-amount', '2000');
    expect(balances(el)).toEqual(['22860,50', '84400,00']);
  });

  it('les trois erreurs de la maquette', () => {
    const { fixture, el } = setup();
    const help = () => el.querySelector('#tr-amount-help')?.textContent?.trim();
    type(fixture, el, '#tr-amount', '0');
    expect(help()).toBe('Le montant doit être supérieur à 0.');
    type(fixture, el, '#tr-amount', '10,555');
    expect(help()).toBe('Deux décimales au maximum.');
    type(fixture, el, '#tr-amount', '30000');
    expect(help()).toContain('Solde insuffisant');
    expect((el.querySelector('.tr-primary') as HTMLButtonElement).disabled).toBe(true);
  });

  it('saisie, vérification, confirmation avec les soldes du serveur', () => {
    const { fixture, el, transfer } = setup();
    type(fixture, el, '#tr-amount', '2000');
    type(fixture, el, '#tr-label', 'Épargne');
    (el.querySelector('.tr-primary') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="transfer-recap"]')?.textContent).toContain('Virement vers compte épargne ····7306 - Épargne');
    (el.querySelector('.tr-primary') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(transfer).toHaveBeenCalledWith({ sourceAccountId: 'aaaa-4821', destinationAccountId: 'bbbb-7306', amount: 2000, description: 'Épargne' });
    expect(el.textContent).toContain('Virement effectué');
    expect(el.textContent).toContain('Nouveaux soldes');
    expect(balances(el)).toEqual(['22860,50', '84400,00']);
  });
});
