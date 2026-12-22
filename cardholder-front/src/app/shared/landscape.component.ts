import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { moroccanHour, skyAt } from './sky';
import { ridge } from './ridge';

/** Relief affiché quand il n'y a pas de paiement à dessiner (connexion, nouveau client). */
const ATLAS = [30, 62, 44, 100, 58, 84, 36, 70, 40];

export interface Summit {
  value: number;
  label: string;
}

/** Le paysage de l'Atlas à l'heure du Maroc. Avec `summits`, chaque sommet est un paiement que l'on peut toucher. */
@Component({
  selector: 'app-landscape',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './landscape.component.html',
  styleUrl: './landscape.component.scss',
  host: { '[attr.data-phase]': 'sky().phase' }
})
export class LandscapeComponent {
  readonly summits = input<Summit[]>([]);
  readonly selected = input<number | null>(null);
  readonly hour = input(moroccanHour(new Date()));
  readonly pick = output<number>();

  protected readonly sky = computed(() => skyAt(this.hour()));
  protected readonly far = ridge([40, 70, 52, 90, 60, 100, 74, 50, 66, 38], 1200, 300, 41);
  protected readonly near = ridge([34, 60, 40, 78, 46, 64, 30], 1200, 120, 19);
  protected readonly range = computed(() =>
    ridge(this.summits().length ? this.summits().map((summit) => summit.value) : ATLAS, 1200, 300, 23)
  );
  protected readonly stars = Array.from({ length: 26 }, (_, i) => ({
    // À droite et sous l'en-tête : jamais sur le texte
    x: 52 + ((i * 61.8 + 7) % 100) * 0.48,
    y: 15 + ((i * 38.2 + 5) % 60) * 0.7,
    size: 1 + (i % 3)
  }));
}
