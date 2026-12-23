import { AccountType, OperationType } from './account.model';

/** ebank-service : AccountOperationDto (espace client). */
export interface MyOperation {
  id: number;
  operationDate: string;
  amount: number;
  type: OperationType;
  description: string;
}

/** ebank-service : BankAccountDto (espace client, GET /api/accounts/me et /me/{id}). */
export interface MyAccount {
  id: string;
  createdAt: string | null;
  balance: number;
  currency: string;
  type: AccountType;
  customerId: number;
  /** Rempli uniquement par GET /api/accounts/me/{id}. */
  operations: MyOperation[];
}

/** GET /api/accounts/me : comptes du client connecte et solde total. */
export interface MyAccounts {
  totalBalance: number;
  currency: string;
  count: number;
  accounts: MyAccount[];
}

/** Filtre de l'historique : Dépôts = CREDIT, Retraits = DEBIT. */
export type OperationFilter = 'ALL' | OperationType;

export const OPERATION_FILTER_LABELS: Record<OperationFilter, string> = {
  ALL: 'Toutes',
  CREDIT: 'Dépôts',
  DEBIT: 'Retraits',
};

/** « Compte courant ····1a2b » : les 4 derniers caracteres de l'identifiant suffisent a distinguer les comptes. */
export function shortAccountId(id: string): string {
  return '····' + id.replace(/-/g, '').slice(-4);
}

/** POST /api/accounts/me/transfer : virement entre deux comptes du client (aucun identifiant client). */
export interface OwnTransferRequest {
  sourceAccountId: string;
  destinationAccountId: string;
  amount: number;
  description: string | null;
}

export interface OwnTransferResult {
  status: string;
  sourceAccountId: string;
  destinationAccountId: string;
  amount: number;
  currency: string;
  sourceBalance: number;
  destinationBalance: number;
}
