import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { ridge, seeded } from './ridge';

const SKIES = ['noon', 'sunset', 'midnight', 'saffron'] as const;

/** Chaque personne a sa fenêtre sur l'Atlas : le relief et l'heure viennent de son identifiant, toujours les mêmes. */
@Component({
  selector: 'app-portrait',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[attr.data-sky]': 'art().sky', 'aria-hidden': 'true' },
  template: `
    <svg viewBox="0 0 100 126">
      <defs><clipPath [attr.id]="clip()"><path [attr.d]="arch" /></clipPath></defs>
      <g [attr.clip-path]="'url(#' + clip() + ')'">
        <path class="sky" d="M0 0h100v126H0z" />
        <circle class="orb" [attr.cx]="art().x" cy="44" r="11" />
        <g transform="translate(0 46)"><path class="far" [attr.d]="art().far.path" /><path class="snow" [attr.d]="art().far.snow" /></g>
        <g transform="translate(0 86)"><path class="near" [attr.d]="art().near.path" /></g>
      </g>
    </svg>`,
  styles: `
    :host { display: block; aspect-ratio: 100 / 126; --sky: #a9d6d3; --orb: #f4b740; --far: #2f8278; --near: #0b5d55; --snow: #fff; }
    :host([data-sky='sunset']) { --sky: #f0a987; --orb: #d9542f; --far: #a3524b; --near: #5a2f3c; --snow: #ffe0c8; }
    :host([data-sky='midnight']) { --sky: #133f52; --orb: #f3efe0; --far: #1f6070; --near: #0a2733; --snow: #bfdde0; }
    :host([data-sky='saffron']) { --sky: #f7d58c; --orb: #fff6df; --far: #cf8f2e; --near: #6b4418; --snow: #fff3d6; }
    svg { display: block; width: 100%; height: 100%; }
    .sky { fill: var(--sky); } .orb { fill: var(--orb); } .far { fill: var(--far); }
    .near { fill: var(--near); } .snow { fill: var(--snow); }`
})
export class PortraitComponent {
  readonly id = input.required<string>();
  protected readonly arch = ARCH;
  protected readonly clip = computed(() => `arch-${this.id()}`);
  protected readonly art = computed(() => {
    let seed = 7;
    for (const letter of this.id()) {
      seed = (seed * 31 + letter.charCodeAt(0)) % 1_000_003;
    }
    const random = seeded(seed);
    const heights = (count: number) => Array.from({ length: count }, () => 30 + random() * 70);
    return {
      sky: SKIES[seed % SKIES.length],
      x: Math.round(30 + random() * 40),
      far: ridge(heights(3), 100, 80, seed),
      near: ridge(heights(3), 100, 40, seed + 5)
    };
  });
}

/** Arc outrepassé brisé, celui des portes de la médina. Repère 100 × 126. */
export const ARCH = 'M17 126V76C7 62 8 40 22 25 30 16 41 10 50 4 59 10 70 16 78 25 92 40 93 62 83 76V126Z';
