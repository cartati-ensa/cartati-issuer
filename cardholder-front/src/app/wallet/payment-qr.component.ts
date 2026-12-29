import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { QRCodeModule } from 'angularx-qrcode';
import { WalletCode, qrText } from '../models/wallet.model';
import { ridge } from '../shared/ridge';

/** Durée d'un code côté token-service : sert seulement à placer le soleil. */
const LIFETIME_S = 120;

/** Le code dans une porte de la médina. Le soleil traverse le ciel en 2 minutes : couché, le code ne vaut plus rien. */
@Component({
  selector: 'app-payment-qr',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [QRCodeModule],
  templateUrl: './payment-qr.component.html',
  styleUrl: './payment-qr.component.scss',
  host: { '[attr.data-hour]': 'hour()' }
})
export class PaymentQrComponent {
  readonly code = input<WalletCode | null>(null);
  /** Secondes restantes. */
  readonly left = input(0);

  protected readonly text = computed(() => {
    const code = this.code();
    return code && this.left() > 0 ? qrText(code) : '';
  });
  protected readonly mountains = ridge([40, 90, 30, 60, 100, 45], 360, 110, 12);
  protected readonly sun = computed(() => {
    const course = 1 - Math.min(1, Math.max(0, this.left() / LIFETIME_S));
    return { x: Math.round(180 - Math.cos(course * Math.PI) * 158), y: Math.round(292 - Math.sin(course * Math.PI) * 256) };
  });
  protected readonly hour = computed(() => (this.left() > 60 ? 'day' : this.left() > 20 ? 'gold' : 'dusk'));
}
