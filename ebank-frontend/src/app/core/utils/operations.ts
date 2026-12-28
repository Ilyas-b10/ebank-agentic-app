import { MyOperation } from '../models/my-account.model';

export type OperationKind = 'DEPOSIT' | 'WITHDRAWAL' | 'TRANSFER';

export const OPERATION_KIND_LABELS: Record<OperationKind, string> = {
  DEPOSIT: 'Dépôt',
  WITHDRAWAL: 'Retrait',
  TRANSFER: 'Virement',
};

/** Operation enrichie pour l'affichage : nature, montant signe et solde du compte juste apres. */
export interface DisplayOperation extends MyOperation {
  kind: OperationKind;
  signed: number;
  balanceAfter: number;
}

export interface OperationGroup {
  key: string;
  title: string;
  items: DisplayOperation[];
}

/**
 * Nature d'une operation : les virements entre comptes sont enregistres par ebank-service avec un libelle
 * « Virement vers … » / « Virement depuis … » ; le reste est un depot (credit) ou un retrait (debit).
 */
export function operationKind(op: Pick<MyOperation, 'type' | 'description'>): OperationKind {
  if (/^virement\b/i.test((op.description ?? '').trim())) return 'TRANSFER';
  return op.type === 'CREDIT' ? 'DEPOSIT' : 'WITHDRAWAL';
}

/**
 * Ajoute le solde apres chaque operation, a partir du solde actuel du compte. Le serveur renvoie l'historique
 * complet du compte, du plus recent au plus ancien : le solde apres la plus recente est le solde actuel.
 */
export function withBalanceAfter(operations: MyOperation[], currentBalance: number): DisplayOperation[] {
  const sorted = [...operations].sort((a, b) => b.operationDate.localeCompare(a.operationDate) || b.id - a.id);
  let balance = currentBalance;
  return sorted.map((op) => {
    const signed = op.type === 'CREDIT' ? op.amount : -op.amount;
    const display: DisplayOperation = { ...op, kind: operationKind(op), signed, balanceAfter: round2(balance) };
    balance -= signed;
    return display;
  });
}

/** Variation nette (credits − debits) depuis le premier jour du mois de `now`, heure locale. */
export function monthDelta(operations: MyOperation[], now = new Date()): number {
  const start = new Date(now.getFullYear(), now.getMonth(), 1).getTime();
  const total = operations
    .filter((op) => new Date(op.operationDate).getTime() >= start)
    .reduce((sum, op) => sum + (op.type === 'CREDIT' ? op.amount : -op.amount), 0);
  return round2(total);
}

/** Regroupe par jour local (« Aujourd'hui », « Hier », « lundi 21 décembre »), dans l'ordre recu. */
export function groupByDay(operations: DisplayOperation[], now = new Date()): OperationGroup[] {
  const groups: OperationGroup[] = [];
  for (const op of operations) {
    const date = new Date(op.operationDate);
    const key = dayKey(date);
    let group = groups[groups.length - 1];
    if (!group || group.key !== key) {
      group = { key, title: dayTitle(date, now), items: [] };
      groups.push(group);
    }
    group.items.push(op);
  }
  return groups;
}

export function dayTitle(date: Date, now = new Date()): string {
  const yesterday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1);
  if (dayKey(date) === dayKey(now)) return 'Aujourd’hui';
  if (dayKey(date) === dayKey(yesterday)) return 'Hier';
  const sameYear = date.getFullYear() === now.getFullYear();
  const text = new Intl.DateTimeFormat('fr-FR', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    ...(sameYear ? {} : { year: 'numeric' }),
  }).format(date);
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** « 14:32 ». */
export function timeOf(iso: string): string {
  return new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' }).format(new Date(iso));
}

/** « mercredi 23 décembre 2026 à 14:32 ». */
export function longDateTime(iso: string): string {
  const date = new Date(iso);
  const day = new Intl.DateTimeFormat('fr-FR', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }).format(date);
  return `${day} à ${timeOf(iso)}`;
}

function dayKey(date: Date): string {
  return `${date.getFullYear()}-${date.getMonth()}-${date.getDate()}`;
}

function round2(value: number): number {
  return Math.round(value * 100) / 100;
}
