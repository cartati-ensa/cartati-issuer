import { HttpHeaders, HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed, discardPeriodicTasks, fakeAsync, tick } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { CardholderCard, CardholderOperation } from '../models/cardholder.model';
import { qrText } from '../models/wallet.model';
import { CardholderService } from '../services/cardholder.service';
import { PhoneDialogComponent } from './phone-dialog.component';

const CARD: CardholderCard = {
  cardToken: 'carte-1', maskedPan: '400000******7899', expiryMonth: 9, expiryYear: 2030, status: 'ACTIVE', cardType: 'DEBIT',
  dailyLimitCents: null, monthlyLimitCents: null
};
const payment = (id: string, values: Partial<CardholderOperation> = {}): CardholderOperation => ({
  transactionId: id, status: 'AUTORISEE', declineCode: null, authorizationCode: 'A1', amountCents: 8900, currency: 'MAD',
  maskedPan: CARD.maskedPan, requestedAt: '', respondedAt: '', capturedAmountCents: null, refundedAmountCents: null, ...values
});

describe('PhoneDialogComponent', () => {
  let bank: jasmine.SpyObj<CardholderService>;
  let fixture: ComponentFixture<PhoneDialogComponent>;
  let closed: boolean[];

  const root = () => fixture.nativeElement as HTMLElement;
  const text = () => root().textContent!.replace(/\s+/g, ' ');
  const operations = (...content: CardholderOperation[]) =>
    bank.operations.and.returnValue(of({ content, number: 0, size: 5, totalElements: 0, totalPages: 1, first: true, last: true }));
  const code = (seconds: number) => of(new HttpResponse({
    body: { token: 'tok_12345678', cryptogram: 'ABCDEF01', expiresAt: new Date(Date.now() + seconds * 1000).toISOString() },
    headers: new HttpHeaders()
  }));
  const open = (inWallet: boolean) => {
    fixture = TestBed.createComponent(PhoneDialogComponent);
    fixture.componentRef.setInput('card', { ...CARD, inWallet });
    closed = [];
    fixture.componentInstance.closed.subscribe((changed) => closed.push(changed));
    fixture.detectChanges();
    fixture.detectChanges();
  };
  const type = (selector: string, value: string) => {
    const field = root().querySelector<HTMLInputElement>(selector)!;
    field.value = value;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const submit = () => {
    root().querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    fixture.detectChanges();
  };

  beforeEach(() => {
    bank = jasmine.createSpyObj('CardholderService', ['addToWallet', 'walletCode', 'operations']);
    operations();
    bank.walletCode.and.callFake(() => code(120));
    TestBed.configureTestingModule({
      imports: [PhoneDialogComponent], providers: [{ provide: CardholderService, useValue: bank }]
    });
  });

  it('le QR suit le format lu par le terminal, sans numéro de carte', () => {
    expect(qrText({ token: 'tok_12345678', cryptogram: 'ABCDEF01', expiresAt: '' })).toBe('CARTATI1:tok_12345678:ABCDEF01');
  });

  it('ajoute la carte avec ce que le client recopie, puis montre le code', () => {
    bank.addToWallet.and.returnValue(of({}));
    open(false);
    expect(bank.walletCode).not.toHaveBeenCalled();
    type('#hidden', '12 34a56');
    type('#cvv', '321');
    submit();
    expect(bank.addToWallet).toHaveBeenCalledOnceWith('carte-1', '4000001234567899', '321');
    expect(root().querySelector('qrcode')).not.toBeNull();
    expect(root().querySelector('form')).toBeNull();
    root().querySelector<HTMLButtonElement>('.choices .btn')!.click();
    expect(closed).toEqual([true]);
  });

  it('chiffres manquants ou faux : un message, et rien d’ajouté', () => {
    bank.addToWallet.and.returnValue(throwError(() => ({ status: 422 })));
    open(false);
    type('#hidden', '123');
    submit();
    expect(bank.addToWallet).not.toHaveBeenCalled();
    expect(text()).toContain('Il faut les 6 chiffres cachés');

    type('#hidden', '123456');
    type('#cvv', '000');
    submit();
    expect(text()).toContain('ne correspondent pas à votre carte');
    expect(root().querySelector<HTMLInputElement>('#cvv')!.value).toBe('');
    expect(bank.walletCode).not.toHaveBeenCalled();
  });

  it('code expiré : le QR disparaît, et un nouveau est demandé', fakeAsync(() => {
    bank.walletCode.and.callFake(() => code(2));
    open(true);
    expect(root().querySelector('qrcode')).not.toBeNull();
    tick(2100);
    fixture.detectChanges();
    expect(root().querySelector('qrcode')).toBeNull();
    expect(text()).toContain('Ce code a expiré');
    root().querySelector<HTMLButtonElement>('.over .btn')!.click();
    fixture.detectChanges();
    expect(bank.walletCode).toHaveBeenCalledTimes(2);
    expect(root().querySelector('qrcode')).not.toBeNull();
    discardPeriodicTasks();
  }));

  it('annonce le paiement du terminal, pas un ancien ni celui d’une autre carte', fakeAsync(() => {
    operations(payment('ancien'));
    open(true);
    operations(payment('autre', { maskedPan: '400000******1111' }), payment('ancien'));
    tick(3000);
    fixture.detectChanges();
    expect(root().querySelector('qrcode')).not.toBeNull();

    operations(payment('nouveau'), payment('ancien'));
    tick(3000);
    fixture.detectChanges();
    expect(text()).toContain('C’est payé');
    expect(text()).toContain('89,00 MAD');
    discardPeriodicTasks();
  }));

  it('explique un refus', fakeAsync(() => {
    open(true);
    operations(payment('nouveau', { status: 'REFUSEE', declineCode: 'PLAFOND_DEPASSE' }));
    tick(3000);
    fixture.detectChanges();
    expect(text()).toContain('Paiement refusé');
    expect(text()).toContain('plafond dépassé');
    discardPeriodicTasks();
  }));

  it('carte oubliée par la banque : propose de l’ajouter ; service arrêté : propose de réessayer', () => {
    bank.walletCode.and.returnValue(throwError(() => ({ status: 409 })));
    open(true);
    expect(root().querySelector('#hidden')).not.toBeNull();
    expect(text()).toContain('n’est plus sur votre téléphone');
    fixture.destroy();

    bank.walletCode.and.returnValue(throwError(() => ({ status: 503 })));
    open(true);
    expect(root().querySelector('.over .btn')!.textContent).toContain('Réessayer');
  });
});
