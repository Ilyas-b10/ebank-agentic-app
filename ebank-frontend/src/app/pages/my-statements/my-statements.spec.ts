import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { MonthlyStatement, monthLabel, previousMonth } from '../../core/models/statement.model';
import { StatementService } from '../../core/services/statement.service';
import { MyStatements, pdfFilename } from './my-statements';

const statement = (id: number, accountType: MonthlyStatement['accountType'], month: string): MonthlyStatement => ({
  id, accountId: 'aaaa-4821', accountType, currency: 'MAD', month, openingBalance: 1000, closingBalance: 1399.9,
  totalDebit: 100.1, totalCredit: 500, operationCount: 2, generatedAt: '2026-12-01T01:00:00Z',
});
const list = [statement(1, 'CURRENT_ACCOUNT', '2026-11'), statement(2, 'SAVING_ACCOUNT', '2026-11')];

function setup(service: Partial<StatementService>) {
  TestBed.configureTestingModule({ providers: [provideRouter([]), { provide: StatementService, useValue: service }] });
  const fixture = TestBed.createComponent(MyStatements);
  fixture.detectChanges();
  return { fixture, el: fixture.nativeElement as HTMLElement };
}

describe('Mes relevés', () => {
  it('liste, filtre par compte et ouvre le détail avec les montants', () => {
    const getOne = vi.fn(() => of({
      statement: list[0],
      lines: [
        { date: '2026-11-05T08:00:00Z', type: 'CREDIT' as const, description: 'Salaire', amount: 500, balanceAfter: 1500 },
        { date: '2026-11-20T08:00:00Z', type: 'DEBIT' as const, description: 'Courses', amount: 100.1, balanceAfter: 1399.9 },
      ],
    }));
    const { fixture, el } = setup({ getMine: () => of(list), getOne });
    expect(el.querySelectorAll('[data-testid="statement-row"]').length).toBe(2);

    Array.from(el.querySelectorAll<HTMLElement>('.eb-chip')).find((c) => c.textContent?.includes('Courant'))!.click();
    fixture.detectChanges();
    const rows = el.querySelectorAll<HTMLElement>('[data-testid="statement-row"]');
    expect(rows.length).toBe(1);
    expect(rows[0].textContent).toContain('Novembre 2026');

    rows[0].click();
    fixture.detectChanges();
    expect(getOne).toHaveBeenCalledWith(1);
    const totals = el.querySelector('[data-testid="statement-totals"]')!.textContent!;
    expect(totals).toContain('1\u00a0000,00');
    expect(totals).toContain('100,10');
    const lines = el.querySelectorAll('[data-testid="statement-line"]');
    expect(lines.length).toBe(2);
    expect(lines[1].textContent).toContain('−100,10');
  });

  it('état vide et service indisponible', () => {
    expect(setup({ getMine: () => of([]) }).el.textContent).toContain('Aucun relevé pour le moment');
    TestBed.resetTestingModule();
    const { el } = setup({ getMine: () => throwError(() => new HttpErrorResponse({ status: 503 })) });
    expect(el.textContent).toContain('Service des relevés indisponible');
  });

  it('nom du PDF et libellés de mois', () => {
    expect(pdfFilename(list[1])).toBe('releve-epargne-4821-2026-11.pdf');
    expect(monthLabel('2026-08')).toBe('Août 2026');
    expect(previousMonth(new Date(2027, 0, 15))).toBe('2026-12');
  });
});
