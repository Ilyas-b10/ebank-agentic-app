import { ACCOUNT_TYPE_LABELS, formatMoney } from './format';

describe('formatMoney', () => {
  it('affiche la devise et deux décimales au plus', () => {
    const text = formatMoney(1500.5);
    expect(text).toContain('MAD');
    expect(text.replace(/\s/g, '')).toContain('1500,5');
  });

  it('libellés des types de compte', () => {
    expect(ACCOUNT_TYPE_LABELS.SAVING_ACCOUNT).toBe('Compte épargne');
  });
});
