import { MyOperation } from '../models/my-account.model';
import { groupByDay, monthDelta, operationKind, withBalanceAfter } from './operations';

const ops: MyOperation[] = [
  { id: 3, operationDate: '2026-12-23T10:15:00', amount: 500, type: 'DEBIT', description: 'Retrait guichet' },
  { id: 2, operationDate: '2026-12-22T09:00:00', amount: 2000, type: 'DEBIT', description: 'Virement vers compte épargne ····7306' },
  { id: 1, operationDate: '2026-11-28T08:00:00', amount: 14500, type: 'CREDIT', description: 'Salaire' },
];

describe('opérations', () => {
  it('reconnaît la nature', () => {
    expect(operationKind(ops[0])).toBe('WITHDRAWAL');
    expect(operationKind(ops[1])).toBe('TRANSFER');
    expect(operationKind(ops[2])).toBe('DEPOSIT');
  });

  it('calcule le solde après chaque opération à partir du solde actuel', () => {
    const display = withBalanceAfter(ops, 24860.5);
    expect(display.map((o) => o.balanceAfter)).toEqual([24860.5, 25360.5, 27360.5]);
    expect(display[0].signed).toBe(-500);
  });

  it('variation depuis le 1er du mois', () => {
    expect(monthDelta(ops, new Date('2026-12-23T12:00:00'))).toBe(-2500);
  });

  it('regroupe par jour', () => {
    const groups = groupByDay(withBalanceAfter(ops, 24860.5), new Date('2026-12-23T12:00:00'));
    expect(groups.map((g) => g.title)).toEqual(['Aujourd’hui', 'Hier', 'Samedi 28 novembre']);
  });
});
