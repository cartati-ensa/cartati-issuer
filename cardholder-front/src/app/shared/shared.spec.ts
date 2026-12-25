import { inWords } from './words';
import { ridge } from './ridge';
import { moroccanHour, skyAt } from './sky';

describe('Paysage', () => {
  it('le plus gros paiement donne le plus haut sommet', () => {
    const { peaks } = ridge([1000, 90000, 20000], 1200, 300);
    expect(peaks.length).toBe(3);
    expect(Math.min(...peaks.map((peak) => peak.y))).toBe(peaks[1].y);
    expect(peaks[2].y).toBeLessThan(peaks[0].y);
  });

  it('est stable et reste dans le cadre, même avec un seul paiement', () => {
    expect(ridge([5], 1200, 300)).toEqual(ridge([5], 1200, 300));
    expect(ridge([0, 0], 1200, 300).path).not.toContain('NaN');
  });

  it('suit l’heure du Maroc', () => {
    expect(moroccanHour(new Date('2026-12-22T19:30:00Z'))).toBeGreaterThanOrEqual(19.5);
    expect([7, 12, 18, 23, 2].map((hour) => skyAt(hour).phase)).toEqual(['dawn', 'day', 'dusk', 'night', 'night']);
  });
});

describe('Montant en lettres', () => {
  it('suit les règles des nombres français', () => {
    expect(inWords(7100)).toBe('soixante et onze dirhams');
    expect(inWords(28000)).toBe('deux cent quatre-vingts dirhams');
    expect(inWords(8000000)).toBe('quatre-vingt mille dirhams');
    expect(inWords(0)).toBe('zéro dirham');
  });
});
