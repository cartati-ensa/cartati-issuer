import { ChangeDetectionStrategy, Component, Input, computed, signal } from '@angular/core';
import { QRCodeModule } from 'angularx-qrcode';
import {
  IonCard, IonCardContent, IonCardHeader, IonCardTitle, IonText
} from '@ionic/angular/standalone';
import { WalletPaymentCode } from '../models/wallet.model';

/**
 * Affichage du QR de paiement (CFL-56). Encode uniquement le token et le cryptogramme du canal
 * MOBILE_WALLET — aucun PAN, CVV, OTP ni JWT. Tant que la charge utile n'est pas fournie (null),
 * aucun QR n'est affiché : le composant n'est donc jamais une démo trompeuse dans le parcours réel.
 * La source de données (CFL-45 / CFL-55) n'étant pas publiée, il n'est encore branché à aucune route ;
 * il est vérifié par des fixtures de test, clairement identifiées comme telles.
 */
@Component({
  selector: 'app-payment-qr',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [QRCodeModule, IonCard, IonCardHeader, IonCardTitle, IonCardContent, IonText],
  templateUrl: './payment-qr.component.html',
  styleUrl: './payment-qr.component.scss'
})
export class PaymentQrComponent {
  private readonly code = signal<WalletPaymentCode | null>(null);

  /** Charge utile MOBILE_WALLET à présenter. Null tant que CFL-45/CFL-55 ne la fournissent pas. */
  @Input() set paymentCode(value: WalletPaymentCode | null) {
    this.code.set(value ?? null);
  }

  /** Données réellement encodées dans le QR : token + cryptogramme seulement, aucun secret porteur. */
  protected readonly payload = computed(() => {
    const code = this.code();
    return code ? JSON.stringify({ token: code.token, cryptogram: code.cryptogram }) : '';
  });

  protected readonly available = computed(() => this.payload().length > 0);
}
