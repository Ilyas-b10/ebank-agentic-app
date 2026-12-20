/** analytics-service : indicateurs calcules par Kafka Streams a partir des OperationEvent d'ebank-service. */
export type OperationCategory = 'DEPOSIT' | 'WITHDRAWAL' | 'TRANSFER';

export interface Amount {
  count: number;
  total: number;
}

export interface OperationStats {
  count: number;
  debit: Amount;
  credit: Amount;
  deposits: Amount;
  withdrawals: Amount;
  transfersOut: Amount;
  transfersIn: Amount;
}

export interface CategoryTotals {
  category: OperationCategory;
  count: number;
  total: number;
}

export interface TimelinePoint {
  start: string;
  count: number;
  debitTotal: number;
  creditTotal: number;
}

export interface AccountTotals {
  accountId: string;
  count: number;
  debitTotal: number;
  creditTotal: number;
}

/** GET /api/analytics/summary (windowSize et bucket au format ISO-8601, ex. PT1M, PT1H, PT24H). */
export interface AnalyticsSummary {
  from: string;
  to: string;
  windowSize: string;
  bucket: string;
  totals: OperationStats;
  net: number;
  activeAccounts: number;
  categories: CategoryTotals[];
  timeline: TimelinePoint[];
  topAccounts: AccountTotals[];
}

/** Evenement SSE "operation" de GET /api/analytics/stream. */
export interface LiveOperation {
  eventId: string;
  accountId: string;
  type: 'DEBIT' | 'CREDIT';
  category: OperationCategory;
  amount: number;
  operationDate: string;
}

export type LiveStatus = 'connecting' | 'live' | 'offline';

export const CATEGORY_LABELS: Record<OperationCategory, string> = {
  DEPOSIT: 'Dépôts',
  WITHDRAWAL: 'Retraits',
  TRANSFER: 'Virements',
};

export const LIVE_CATEGORY_LABELS: Record<OperationCategory, string> = {
  DEPOSIT: 'Dépôt',
  WITHDRAWAL: 'Retrait',
  TRANSFER: 'Virement',
};
