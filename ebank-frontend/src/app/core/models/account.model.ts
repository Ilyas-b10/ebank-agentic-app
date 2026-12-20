import { Customer } from './customer.model';

/** ebank-service : enums AccountType / OperationType. */
export type AccountType = 'CURRENT_ACCOUNT' | 'SAVING_ACCOUNT';
export type OperationType = 'DEBIT' | 'CREDIT';

/** ebank-service : entite AccountOperation (bankAccount est WRITE_ONLY, donc absent du JSON). */
export interface AccountOperation {
  id: number;
  operationDate: string;
  amount: number;
  type: OperationType;
  description: string;
}

/**
 * ebank-service : entite BankAccount (GET /api/accounts et /api/accounts/{id}).
 * customer est enrichi via OpenFeign ; si customer-service est indisponible,
 * le fallback renvoie name = email = "Not Available".
 */
export interface BankAccount {
  id: string;
  createdAt: string;
  balance: number;
  currency: string;
  type: AccountType;
  customerId: number;
  customer: Customer | null;
  accountOperations: AccountOperation[];
}
