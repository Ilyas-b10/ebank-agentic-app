/**
 * Montants affiches comme dans la maquette : « 24 860,50 » (espace insecable entre les milliers, virgule decimale).
 * La devise est ajoutee par le gabarit, pour pouvoir lui donner une taille differente.
 */
export function formatAmount(value: number, decimals = 2): string {
  const sign = value < 0 ? '−' : '';
  const [int, dec] = Math.abs(value).toFixed(decimals).split('.');
  const grouped = int.replace(/\B(?=(\d{3})+$)/g, '\u00a0');
  return sign + grouped + (dec ? ',' + dec : '');
}

/** « +1 500,00 » ou « −1 500,00 » : montant signe d'une operation. */
export function formatSigned(value: number, decimals = 2): string {
  return (value >= 0 ? '+' : '−') + formatAmount(Math.abs(value), decimals);
}

/** Partie entiere et partie decimale separees (« 24 860 » et « ,50 ») pour les grands montants. */
export function splitAmount(value: number): { int: string; dec: string } {
  const text = formatAmount(value);
  const comma = text.lastIndexOf(',');
  return comma < 0 ? { int: text, dec: '' } : { int: text.slice(0, comma), dec: text.slice(comma) };
}

/**
 * Lit un montant saisi (« 1 500,50 », « 1500.5 »). Renvoie null si le texte n'est pas un nombre.
 * Les espaces (y compris insecables) sont ignores.
 */
export function parseAmount(text: string): number | null {
  const normalized = text.trim().replace(/[\s\u00a0\u202f]/g, '').replace(',', '.');
  if (!normalized || !/^-?\d*(\.\d*)?$/.test(normalized) || normalized === '.' || normalized === '-') return null;
  const value = Number(normalized);
  return Number.isFinite(value) ? value : null;
}

/** Nombre de decimales saisies (« 12,345 » → 3). */
export function decimalCount(text: string): number {
  const normalized = text.trim().replace(/[\s\u00a0\u202f]/g, '').replace(',', '.');
  const dot = normalized.indexOf('.');
  return dot < 0 ? 0 : normalized.length - dot - 1;
}
