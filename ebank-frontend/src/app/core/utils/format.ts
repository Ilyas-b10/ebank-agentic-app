import { AccountType } from '../models/account.model';

export function formatMoney(value: number, currency = 'MAD'): string {
  return new Intl.NumberFormat('fr-FR', { style: 'currency', currency, maximumFractionDigits: 2 }).format(value);
}

export const ACCOUNT_TYPE_LABELS: Record<AccountType, string> = {
  CURRENT_ACCOUNT: 'Compte courant',
  SAVING_ACCOUNT: 'Compte épargne',
};
