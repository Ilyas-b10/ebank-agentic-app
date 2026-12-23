/** credit-service : demandes de credit (GET/POST /api/credits). */
export type CreditStatus = 'EN_ATTENTE' | 'ACCEPTEE' | 'REFUSEE';
export type CreditChannel = 'ANGULAR' | 'TELEGRAM';
export type CreditDecision = 'ACCEPTER' | 'REFUSER';

export interface CreditRequest {
  id: number;
  reference: string;
  clientId: number;
  amount: number;
  durationMonths: number;
  status: CreditStatus;
  decisionReason: string | null;
  channel: CreditChannel;
  submittedAt: string;
  decidedAt: string | null;
}

/** Corps d'un depot : volontairement sans identifiant client (l'identite vient du jeton). */
export interface SubmitCreditRequest {
  amount: number;
  durationMonths: number;
}

export interface CreditRules {
  amountMax: number;
  durationMin: number;
  durationMax: number;
}

export interface CreditStats {
  from: string | null;
  to: string | null;
  pending: number;
  accepted: number;
  refused: number;
  total: number;
  decidedCount: number;
  averageDecisionDelayHours: number | null;
  averageDecisionDelay: string | null;
}

export interface CreditFilters {
  status?: CreditStatus | null;
  channel?: CreditChannel | null;
  clientId?: number | null;
  /** Dates ISO (yyyy-MM-dd), bornes incluses, sur la date de depot. */
  from?: string | null;
  to?: string | null;
}

export const CREDIT_STATUS_LABELS: Record<CreditStatus, string> = {
  EN_ATTENTE: 'En attente',
  ACCEPTEE: 'Acceptée',
  REFUSEE: 'Refusée',
};

/** Classes Bootstrap des badges de statut. */
export const CREDIT_STATUS_CLASSES: Record<CreditStatus, string> = {
  EN_ATTENTE: 'bg-warning-subtle text-warning-emphasis',
  ACCEPTEE: 'bg-success-subtle text-success-emphasis',
  REFUSEE: 'bg-danger-subtle text-danger-emphasis',
};

export const CREDIT_STATUS_ICONS: Record<CreditStatus, string> = {
  EN_ATTENTE: 'bi-hourglass-split',
  ACCEPTEE: 'bi-check-circle-fill',
  REFUSEE: 'bi-x-circle-fill',
};

export const CREDIT_CHANNEL_LABELS: Record<CreditChannel, string> = {
  ANGULAR: 'Web',
  TELEGRAM: 'Telegram',
};

export const CREDIT_CHANNEL_ICONS: Record<CreditChannel, string> = {
  ANGULAR: 'bi-globe2',
  TELEGRAM: 'bi-telegram',
};

/** « 18 mois (1 an et 6 mois) ». */
export function formatDuration(months: number): string {
  const years = Math.floor(months / 12);
  const rest = months % 12;
  if (years === 0) return `${months} mois`;
  const y = `${years} an${years > 1 ? 's' : ''}`;
  return rest ? `${months} mois (${y} et ${rest} mois)` : `${months} mois (${y})`;
}

/** GET /api/credits/simulation : simulation indicative a mensualites constantes (rien n'est enregistre). */
export interface CreditSimulation {
  amount: number;
  durationMonths: number;
  /** Taux annuel en pourcentage (ex. 5.5). */
  annualRate: number;
  monthlyPayment: number;
  totalRepaid: number;
  /** Cout total du credit (interets). */
  totalCost: number;
}
