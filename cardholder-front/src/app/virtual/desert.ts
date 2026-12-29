/** Durée de vie d'une carte virtuelle côté banque : sert seulement à placer le soleil. */
const LIFETIME_MS = 2 * 3_600_000;

export interface Desert {
  /** Le ciel change avec le temps qui reste : le jour, l'or, puis le crépuscule. */
  hour: 'day' | 'gold' | 'dusk';
  sunY: number;
}

/** CFL-55 : une carte virtuelle vit jusqu'au coucher de son soleil. */
export function desertAt(expiresAt: string, now: number): Desert {
  const left = Math.min(1, Math.max(0, (Date.parse(expiresAt) - now) / LIFETIME_MS));
  return { hour: left > 0.5 ? 'day' : left > 0.2 ? 'gold' : 'dusk', sunY: Math.round(126 - 78 * left) };
}

/** « encore 1 h 42 », « encore 12 min ». Vide quand la carte a expiré. */
export function timeLeft(expiresAt: string, now: number): string {
  const minutes = Math.ceil((Date.parse(expiresAt) - now) / 60_000);
  if (minutes <= 0) {
    return '';
  }
  const hours = Math.floor(minutes / 60);
  return hours ? `encore ${hours} h${minutes % 60 ? ` ${String(minutes % 60).padStart(2, '0')}` : ''}` : `encore ${minutes} min`;
}
