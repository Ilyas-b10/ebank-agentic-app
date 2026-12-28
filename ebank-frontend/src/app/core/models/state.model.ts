import { BankAccount } from './account.model';

export type LoadStatus = 'LOADING' | 'LOADED' | 'ERROR';

/** Etat generique d'un chargement. */
export interface LoadState<T> {
  status: LoadStatus;
  data: T | null;
  errorMessage: string | null;
  /** true si le service ne repond pas (gateway injoignable, 502/503/504) : etat « service indisponible ». */
  unavailable?: boolean;
}

/** Etat de la liste des comptes. */
export interface AccountListState {
  status: LoadStatus;
  data: BankAccount[];
  errorMessage: string | null;
}
