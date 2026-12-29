import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { CardholderCard } from '../models/cardholder.model';
import { groupDigits } from '../shared/money';
import { ridge, seeded } from '../shared/ridge';
import { desertAt } from '../virtual/desert';

/** Quatre heures de la journée : chaque carte en garde une, choisie par ses derniers chiffres. */
const SKIES = ['noon', 'sunset', 'midnight', 'saffron'] as const;

/** Une carte bancaire. Son paysage est unique : il est tiré de son numéro masqué, toujours le même. */
@Component({
  selector: 'app-bank-card',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './bank-card.component.html',
  styleUrl: './bank-card.component.scss',
  host: { '[attr.data-sky]': "desert() ? 'desert-' + desert()!.hour : art().sky", '[class.off]': "card().status !== 'ACTIVE'" }
})
export class BankCardComponent {
  readonly card = input.required<CardholderCard>();
  /** Numéro complet : seulement à l'émission, quand l'agence remet la carte. */
  readonly fullNumber = input('');

  /** Heure affichée : seulement pour le soleil d'une carte virtuelle. */
  readonly now = input(Date.now());

  protected readonly desert = computed(() => {
    const virtual = this.card().virtualCard;
    return virtual ? desertAt(virtual.expiresAt, this.now()) : null;
  });

  protected readonly art = computed(() => {
    const last4 = Number(this.card().maskedPan.slice(-4)) || 0;
    const random = seeded(last4 * 37 + 11);
    const heights = (count: number) => Array.from({ length: count }, () => 25 + random() * 75);
    return {
      sky: SKIES[last4 % SKIES.length],
      orb: { x: Math.round(186 + random() * 80), y: Math.round(66 + random() * 18), r: Math.round(18 + random() * 16) },
      far: ridge(heights(5), 340, 120, last4 + 3),
      near: ridge(heights(4), 340, 104, last4 + 29)
    };
  });

  protected readonly number = computed(() => {
    if (this.fullNumber()) {
      return groupDigits(this.fullNumber());
    }
    const pan = this.card().maskedPan;
    return `${pan.slice(0, 4)} •••• •••• ${pan.slice(-4)}`;
  });

  protected readonly expiry = computed(() =>
    `${String(this.card().expiryMonth).padStart(2, '0')}/${String(this.card().expiryYear).slice(-2)}`
  );

  protected readonly type = computed(() =>
    this.card().virtualCard ? 'Virtuelle' : ({ DEBIT: 'Débit', CREDIT: 'Crédit', PREPAID: 'Prépayée' })[this.card().cardType] ?? this.card().cardType
  );

  protected readonly state = computed(() =>
    ({
      ACTIVE: '', BLOCKED: 'Bloquée', EXPIRED: 'Expirée',
      CANCELLED: this.card().cardType === 'PREPAID' ? 'Clôturée' : 'Annulée'
    })[this.card().status]
  );
}
