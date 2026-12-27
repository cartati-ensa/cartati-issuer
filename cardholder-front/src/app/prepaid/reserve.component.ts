import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { Prepaid } from '../models/cardholder.model';
import { money } from '../shared/money';
import { ridge } from '../shared/ridge';

const EMPTY = 184;
const FULL = 90;
const MOUNTAINS = ridge([1, 3, 24, 100, 58], 340, 72, 21);

/** Hauteur de l'eau pour ce solde. Même quelques dirhams se voient ; au-delà du plafond, le lac est plein. */
export function waterLine(cents: number, maxCents: number): number {
  if (cents <= 0) {
    return EMPTY;
  }
  return Math.round(EMPTY - (EMPTY - FULL) * Math.min(1, Math.max(0.06, cents / maxCents)));
}

/** Le solde d'une carte prépayée est un lac de montagne : plein, il atteint le plafond de la carte. */
@Component({
  selector: 'app-reserve',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="lake">
      <svg viewBox="0 0 340 190" preserveAspectRatio="xMidYMax slice" aria-hidden="true">
        <circle class="sun" cx="290" cy="44" r="17" />
        <g transform="translate(0 36)">
          <path class="far" [attr.d]="mountains.path" />
          <path class="snow" [attr.d]="mountains.snow" />
        </g>
        <path class="bed" d="M0 84h340v106H0z" />
        <path class="marks" d="M0 108h340M0 126h340M0 144h340M0 162h340" />
        @if (preview(); as line) {
          <g class="water ghost" [style.transform]="'translateY(' + line + 'px)'"><path d="M0 0h340v190H0z" /></g>
        }
        <g class="water" [style.transform]="'translateY(' + line() + 'px)'">
          <path d="M0 0h340v190H0z" />
          <path class="mirror" transform="scale(1 -.62) translate(0 -66)" [attr.d]="mountains.path" />
          <path class="glint" d="M112 9h44M176 9h22M136 19h30M190 27h34" />
        </g>
        <path class="shore" d="M0 80c26-3 34 9 50 26 18 19 20 47 46 62 34 17 108 17 142 2 28-13 26-48 48-68 14-13 28-20 54-19v107H0z" />
        <path class="grass" d="M0 80c26-3 34 9 50 26M340 83c-26-1-40 6-54 19" />
      </svg>
      <p><span>{{ label() }}</span><strong>{{ money(shown()) }}</strong></p>
    </div>`,
  styles: `
    .lake { position: relative; overflow: hidden; border-radius: var(--reserve-radius, 16px); container-type: inline-size; background: #cfe5e1; }
    svg { display: block; width: 100%; aspect-ratio: 340 / 190; }
    .sun { fill: var(--sun); }
    .far { fill: var(--ridge); }
    .snow { fill: #fff; }
    .bed { fill: #d9a45b; }
    .marks { fill: none; stroke: #b9813c; stroke-width: 1.6; stroke-dasharray: 26 7 9 7; }
    .water { fill: #1b8f9e; transition: transform 0.9s cubic-bezier(0.3, 0.9, 0.3, 1); }
    .ghost { fill: #8fd0d2; }
    .mirror { fill: #0f6f7e; }
    .glint { fill: none; stroke: #c9eeee; stroke-width: 2.4; stroke-linecap: round; }
    .shore { fill: var(--bank); }
    .grass { fill: none; stroke: #7dbb8a; stroke-width: 4; stroke-linecap: round; }
    p { position: absolute; top: 5.5%; left: 5%; line-height: 1.15; color: #0b2e2a; }
    span { display: block; font-size: max(0.88rem, 4.4cqi); font-weight: 600; }
    strong { font-size: 7.6cqi; font-weight: 800; letter-spacing: -0.03em; white-space: nowrap; }`
})
export class ReserveComponent {
  readonly prepaid = input.required<Prepaid>();
  /** Solde envisagé, montré avant de valider. */
  readonly next = input<number | null>(null);

  protected readonly mountains = MOUNTAINS;
  protected readonly money = money;

  private readonly rising = computed(() => (this.next() ?? 0) > this.prepaid().balanceCents);
  /** Une recharge annonce le futur niveau ; une clôture vide le lac sous les yeux du client. */
  protected readonly line = computed(() => {
    const { balanceCents, maxBalanceCents } = this.prepaid();
    return waterLine(this.rising() ? balanceCents : this.next() ?? balanceCents, maxBalanceCents);
  });
  protected readonly preview = computed(() =>
    this.rising() ? waterLine(this.next()!, this.prepaid().maxBalanceCents) : null
  );
  protected readonly shown = computed(() =>
    (this.next() ?? this.prepaid().balanceCents) - this.prepaid().reservedBalanceCents
  );
  protected readonly label = computed(() =>
    this.next() === null || this.next() === this.prepaid().balanceCents ? 'Sur la carte' : 'Il y aura'
  );
}
