import { AccountType, OperationType } from './account.model';

/** statement-service : releve mensuel d'un compte (month : AAAA-MM). */
export interface MonthlyStatement {
  id: number;
  accountId: string;
  accountType: AccountType;
  currency: string;
  month: string;
  openingBalance: number;
  closingBalance: number;
  totalDebit: number;
  totalCredit: number;
  operationCount: number;
  generatedAt: string;
}

export interface StatementLine {
  date: string;
  type: OperationType;
  description: string | null;
  amount: number;
  balanceAfter: number;
}

export interface StatementDetail {
  statement: MonthlyStatement;
  lines: StatementLine[];
}

/** Une execution du job Spring Batch. */
export interface StatementRun {
  id: number;
  month: string;
  status: string;
  trigger: string | null;
  read: number;
  created: number;
  existing: number;
  startedAt: string | null;
  endedAt: string | null;
}

/** « Novembre 2026 » pour « 2026-11 ». */
export function monthLabel(month: string): string {
  const [year, m] = month.split('-').map(Number);
  const text = new Intl.DateTimeFormat('fr-FR', { month: 'long', year: 'numeric' }).format(new Date(year, m - 1, 1));
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** Mois precedent au format AAAA-MM : le dernier mois termine. */
export function previousMonth(now = new Date()): string {
  const d = new Date(now.getFullYear(), now.getMonth() - 1, 1);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
}
