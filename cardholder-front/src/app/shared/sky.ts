export type Phase = 'dawn' | 'day' | 'dusk' | 'night';

export interface Sky {
  phase: Phase;
  greeting: string;
  /** Position de l'astre, en % du ciel (0 = gauche / haut). */
  x: number;
  y: number;
}

const DAWN = 6;
const DAY = 8;
const DUSK = 17;
const NIGHT = 19.5;

/** Heure décimale au Maroc, quel que soit le fuseau de l'appareil. */
export function moroccanHour(now: Date): number {
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Africa/Casablanca', hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
  }).formatToParts(now);
  const value = (type: string) => Number(parts.find((part) => part.type === type)?.value ?? 0);
  return value('hour') + value('minute') / 60;
}

/** Le ciel à une heure donnée : le soleil se lève à gauche, culmine à midi et se couche à droite. */
export function skyAt(hour: number): Sky {
  if (hour >= DAWN && hour < NIGHT) {
    const course = (hour - DAWN) / (NIGHT - DAWN);
    return {
      phase: hour < DAY ? 'dawn' : hour < DUSK ? 'day' : 'dusk',
      greeting: hour < 18 ? 'Bonjour' : 'Bonsoir',
      x: 68 + course * 24,
      y: 58 - Math.sin(course * Math.PI) * 40
    };
  }
  const course = ((hour - NIGHT + 24) % 24) / (24 - NIGHT + DAWN);
  return { phase: 'night', greeting: 'Bonsoir', x: 68 + course * 22, y: 26 };
}
