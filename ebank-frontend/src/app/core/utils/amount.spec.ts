import { decimalCount, formatAmount, formatSigned, parseAmount, splitAmount } from './amount';

describe('montants', () => {
  it('formate avec espace insécable et virgule', () => {
    expect(formatAmount(107260.5)).toBe('107\u00a0260,50');
    expect(formatAmount(0)).toBe('0,00');
    expect(formatAmount(-1500)).toBe('−1\u00a0500,00');
    expect(formatAmount(150000, 0)).toBe('150\u00a0000');
  });

  it('signe les opérations', () => {
    expect(formatSigned(2000)).toBe('+2\u00a0000,00');
    expect(formatSigned(-850)).toBe('−850,00');
  });

  it('sépare partie entière et décimales', () => {
    expect(splitAmount(24860.5)).toEqual({ int: '24\u00a0860', dec: ',50' });
  });

  it('lit une saisie', () => {
    expect(parseAmount('1 500,50')).toBe(1500.5);
    expect(parseAmount('1\u00a0500.5')).toBe(1500.5);
    expect(parseAmount('')).toBeNull();
    expect(parseAmount('abc')).toBeNull();
    expect(parseAmount('12a')).toBeNull();
    expect(decimalCount('12,345')).toBe(3);
    expect(decimalCount('12')).toBe(0);
  });
});
