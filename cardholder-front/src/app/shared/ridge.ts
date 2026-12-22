/** Dessin des montagnes. Tout est déterministe : les mêmes données donnent toujours le même relief. */

export interface Peak {
  x: number;
  y: number;
}

export interface Ridge {
  path: string;
  snow: string;
  peaks: Peak[];
}

/** Petit générateur pseudo-aléatoire : le relief est irrégulier mais stable. */
export function seeded(seed: number): () => number {
  let state = (seed % 2147483646) + 1;
  return () => (state = (state * 16807) % 2147483647) / 2147483647;
}

const round = (value: number) => Math.round(value * 10) / 10;

/** Une crête : un sommet par valeur, de gauche à droite, plus la valeur est grande plus il est haut. */
export function ridge(values: number[], width: number, height: number, seed = 7): Ridge {
  const random = seeded(seed);
  const max = Math.max(...values, 1);
  const step = width / values.length;
  const peaks = values.map((value, i) => ({
    x: round((i + 0.5) * step + (random() - 0.5) * step * 0.3),
    // Racine carrée : un petit paiement reste visible à côté d'un gros
    y: round(height * (1 - (0.22 + 0.76 * Math.sqrt(Math.max(value, 0) / max))))
  }));

  // Les bords restent en altitude : la chaîne continue hors du cadre
  const edge = (peak: Peak) => round(Math.min(height * 0.88, peak.y + height * 0.2));
  const points: Peak[] = [{ x: 0, y: edge(peaks[0]) }];
  const shoulders: { left: Peak; right: Peak }[] = [];
  peaks.forEach((peak, i) => {
    const before = points[points.length - 1];
    const left = between(before, peak, 0.5 + random() * 0.2, height * (0.03 + random() * 0.05));
    points.push(left, peak);
    const next = peaks[i + 1];
    const valley = next
      ? { x: round((peak.x + next.x) / 2), y: round(Math.min(height * 0.9, Math.max(peak.y, next.y) + height * 0.14)) }
      : { x: width, y: edge(peak) };
    const right = between(peak, valley, 0.35 + random() * 0.2, -height * (0.02 + random() * 0.04));
    points.push(right, valley);
    shoulders.push({ left, right });
  });

  const snow = peaks
    .map((peak, i) => (peak.y < height * 0.42 ? cap(peak, shoulders[i].left, shoulders[i].right) : ''))
    .join('');
  return {
    path: `M0 ${height}${points.map((p) => `L${p.x} ${p.y}`).join('')}L${width} ${height}Z`,
    snow,
    peaks
  };
}

function between(a: Peak, b: Peak, t: number, dy: number): Peak {
  return { x: round(a.x + (b.x - a.x) * t), y: round(a.y + (b.y - a.y) * t + dy) };
}

/** La neige suit exactement les deux versants, avec un bord en dents de scie. */
function cap(peak: Peak, left: Peak, right: Peak): string {
  const l = between(peak, left, 0.62, 0);
  const r = between(peak, right, 0.8, 0);
  const at = (t: number, dy: number) => between(l, r, t, dy);
  const drop = Math.max(4, (l.y - peak.y) * 0.25);
  const zigzag = [at(0.75, -drop), at(0.55, drop * 0.7), at(0.35, -drop * 0.8), at(0.18, drop * 0.4)];
  return `M${peak.x} ${peak.y}L${r.x} ${r.y}${zigzag.map((p) => `L${p.x} ${p.y}`).join('')}L${l.x} ${l.y}Z`;
}
