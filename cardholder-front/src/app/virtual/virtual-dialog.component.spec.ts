import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { CardholderAccount, NewVirtualCard } from '../models/cardholder.model';
import { CardholderService } from '../services/cardholder.service';
import { desertAt, timeLeft } from './desert';
import { VirtualDialogComponent } from './virtual-dialog.component';

const account = (accountNumber: string): CardholderAccount =>
  ({ accountNumber, balanceCents: 100000, reservedBalanceCents: 0, currency: 'MAD', status: 'ACTIVE' });
/** Numéro inventé pour ce test. */
const ISSUED: NewVirtualCard = {
  cardToken: 'v', pan: '4000001234567899', maskedPan: '400000******7899', cvv: '321', expiryMonth: 9, expiryYear: 2030,
  maxAmountCents: 35000, merchantId: 'M-0001', virtualExpiresAt: new Date(Date.now() + 7_200_000).toISOString()
};

describe('VirtualDialogComponent', () => {
  let bank: jasmine.SpyObj<CardholderService>;
  let fixture: ComponentFixture<VirtualDialogComponent>;
  let closed: boolean[];

  const root = () => fixture.nativeElement as HTMLElement;
  const text = () => root().textContent!.replace(/\s+/g, ' ');
  const click = (selector: string) => {
    root().querySelector<HTMLElement>(selector)!.click();
    fixture.detectChanges();
  };
  const open = (...accounts: CardholderAccount[]) => {
    fixture = TestBed.createComponent(VirtualDialogComponent);
    fixture.componentRef.setInput('accounts', accounts);
    closed = [];
    fixture.componentInstance.closed.subscribe((created) => closed.push(created));
    fixture.detectChanges();
  };
  const ask = (amount: string) => {
    const field = root().querySelector<HTMLInputElement>('#ceiling')!;
    field.value = amount;
    field.dispatchEvent(new Event('input'));
    root().querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    fixture.detectChanges();
  };

  beforeEach(() => {
    bank = jasmine.createSpyObj('CardholderService', ['createVirtualCard']);
    TestBed.configureTestingModule({
      imports: [VirtualDialogComponent], providers: [{ provide: CardholderService, useValue: bank }]
    });
  });

  it('crée la carte, montre le numéro une fois, et prévient avant de le perdre', () => {
    bank.createVirtualCard.and.returnValue(of(ISSUED));
    open(account('ATLAS-1'));
    click('.only input');
    ask('350');
    expect(bank.createVirtualCard).toHaveBeenCalledOnceWith('ATLAS-1', 35000, 'M-0001');
    expect(text()).toContain('4000 0012 3456 7899');
    expect(text()).toContain('321');
    expect(text()).toContain('peut payer 350,00 MAD en tout, seulement au Souk du Mellah');

    root().querySelector('dialog')!.dispatchEvent(new Event('cancel', { cancelable: true }));
    fixture.detectChanges();
    expect(text()).toContain('Avez-vous gardé le numéro ?');
    expect(closed).toEqual([]);
    click('.choices .solid');
    expect(closed).toEqual([true]);
  });

  it('refuse un montant illisible sans appeler la banque', () => {
    open(account('ATLAS-1'));
    ask('beaucoup');
    expect(bank.createVirtualCard).not.toHaveBeenCalled();
    expect(text()).toContain('Indiquez un montant');
    click('.choices .btn');
    expect(closed).toEqual([false]);
  });

  it('plusieurs comptes : le client choisit', () => {
    bank.createVirtualCard.and.returnValue(of({ ...ISSUED, merchantId: null }));
    open(account('ATLAS-1'), account('ATLAS-2'));
    const list = root().querySelector<HTMLSelectElement>('#from')!;
    list.value = 'ATLAS-2';
    list.dispatchEvent(new Event('change'));
    ask('150,50');
    expect(bank.createVirtualCard).toHaveBeenCalledOnceWith('ATLAS-2', 15050, null);
  });

  it('réponse perdue : la carte existe peut-être, la liste est relue', () => {
    bank.createVirtualCard.and.returnValue(throwError(() => ({ status: 0 })));
    open(account('ATLAS-1'));
    ask('100');
    expect(text()).toContain('si une nouvelle carte virtuelle apparaît, bloquez-la');
    click('.choices .btn');
    expect(closed).toEqual([true]);
  });

  it('le soleil se couche avec la carte', () => {
    const now = Date.parse('2026-12-30T10:00:00Z');
    const at = (minutes: number) => new Date(now + minutes * 60_000).toISOString();
    expect(desertAt(at(120), now)).toEqual({ hour: 'day', sunY: 48 });
    expect(desertAt(at(50), now).hour).toBe('gold');
    expect(desertAt(at(0), now)).toEqual({ hour: 'dusk', sunY: 126 });
    expect([120, 65, 12, 0].map((minutes) => timeLeft(at(minutes), now))).toEqual(['encore 2 h', 'encore 1 h 05', 'encore 12 min', '']);
  });
});
