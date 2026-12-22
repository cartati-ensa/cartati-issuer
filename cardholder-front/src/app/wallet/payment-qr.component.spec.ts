import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideIonicAngular } from '@ionic/angular/standalone';
import { PaymentQrComponent } from './payment-qr.component';
import { WalletPaymentCode } from '../models/wallet.model';

// Données FICTIVES de test uniquement — aucun PAN/CVV/OTP/JWT réel. Ne pas réutiliser en production.
const FIXTURE: WalletPaymentCode = {
  token: 'tok_demo_9f2c',
  cryptogram: 'crypto_demo_7a1b',
  currency: 'MAD',
  expiresAt: '2026-12-22T12:00:00Z'
};

describe('PaymentQrComponent (fixtures de test uniquement)', () => {
  let fixture: ComponentFixture<PaymentQrComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PaymentQrComponent],
      providers: [provideIonicAngular()]
    });
    fixture = TestBed.createComponent(PaymentQrComponent);
  });

  it('sans donnée : aucun QR, message d’indisponibilité (pas de faux QR dans le parcours)', () => {
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('qrcode')).toBeNull();
    expect(fixture.nativeElement.textContent).toContain('CFL-45');
  });

  it('avec une charge MOBILE_WALLET : encode uniquement token + cryptogramme', () => {
    fixture.componentInstance.paymentCode = FIXTURE;
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('qrcode')).not.toBeNull();

    const encoded = (fixture.componentInstance as unknown as { payload(): string }).payload();
    expect(JSON.parse(encoded)).toEqual({ token: FIXTURE.token, cryptogram: FIXTURE.cryptogram });

    // Aucun secret porteur ni donnée hors contrat dans le QR.
    expect(encoded).not.toContain('MAD');
    expect(encoded.toLowerCase()).not.toContain('otp');
    expect(encoded.toLowerCase()).not.toContain('pan');
    expect(encoded.toLowerCase()).not.toContain('cvv');
  });
});
