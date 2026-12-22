const MAD = new Intl.NumberFormat('fr-FR', { style: 'currency', currency: 'MAD', currencyDisplay: 'code' });

// Espace insécable normale : l'espace fine est presque invisible dans les grands chiffres
export const money = (cents: number): string => MAD.format(cents / 100).replace(/\u202f/g, '\u00a0');

export const shortPan = (maskedPan: string | null): string =>
  maskedPan ? `•••• ${maskedPan.slice(-4)}` : 'carte inconnue';

/** 16 chiffres par groupes de 4, comme sur une vraie carte. */
export const groupDigits = (pan: string): string => pan.replace(/(\d{4})(?=\d)/g, '$1 ');

/** 0612345678 devient 06 12 34 56 78. */
export const phone = (number: string): string => number.replace(/(\d{2})(?=\d)/g, '$1 ');

/** Dirhams saisis au clavier (« 1 500,50 ») vers des centimes ; null si ce n'est pas un montant. */
export function toCents(text: string): number | null {
  const clean = text.replace(/\s/g, '').replace(',', '.');
  return /^\d{1,9}(\.\d{1,2})?$/.test(clean) ? Math.round(Number(clean) * 100) : null;
}
