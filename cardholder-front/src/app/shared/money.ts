const MAD = new Intl.NumberFormat('fr-FR', { style: 'currency', currency: 'MAD', currencyDisplay: 'code' });

// Espace insécable normale : l'espace fine est presque invisible dans les grands chiffres
export const money = (cents: number): string => MAD.format(cents / 100).replace(/\u202f/g, '\u00a0');

export const shortPan = (maskedPan: string | null): string =>
  maskedPan ? `•••• ${maskedPan.slice(-4)}` : 'carte inconnue';
