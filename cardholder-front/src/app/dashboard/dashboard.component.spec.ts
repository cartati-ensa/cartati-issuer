import { HttpHeaders, HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { CardholderAccount, CardholderCard, CardholderOperation, Prepaid } from '../models/cardholder.model';
import { CardholderService } from '../services/cardholder.service';
import { DashboardComponent } from './dashboard.component';

const account = (values: Partial<CardholderAccount> = {}): CardholderAccount =>
  ({ accountNumber: 'ATLAS-1', balanceCents: 12550, reservedBalanceCents: 2000, currency: 'MAD', status: 'ACTIVE', ...values });

const card = (values: Partial<CardholderCard> = {}): CardholderCard => ({
  cardToken: 'opaque-card-token', maskedPan: '400000******7890', expiryMonth: 12, expiryYear: 2030, status: 'ACTIVE',
  cardType: 'DEBIT', dailyLimitCents: 50000, monthlyLimitCents: null, ...values
});

const operation = (id: string, values: Partial<CardholderOperation> = {}): CardholderOperation => ({
  transactionId: id, status: 'CAPTUREE', declineCode: null, authorizationCode: 'A1B2C3', amountCents: 45900,
  currency: 'MAD', maskedPan: '400000******7890', requestedAt: '2026-12-20T10:00:00Z',
  respondedAt: '2026-12-20T10:00:01Z', capturedAmountCents: 45900, refundedAmountCents: null, ...values
});

describe('DashboardComponent', () => {
  let bank: jasmine.SpyObj<CardholderService>;
  let fixture: ComponentFixture<DashboardComponent>;

  const page = (content: CardholderOperation[], last = true) =>
    of({ content, number: 0, size: 20, totalElements: content.length, totalPages: 1, first: true, last });
  const text = () => (fixture.nativeElement as HTMLElement).textContent!.replace(/\s+/g, ' ');
  const query = <T extends HTMLElement>(selector: string) =>
    (fixture.nativeElement as HTMLElement).querySelector<T>(selector)!;

  beforeEach(() => {
    bank = jasmine.createSpyObj('CardholderService', ['accounts', 'cards', 'operations', 'pendingCodes', 'news', 'blockCard',
      'topUp', 'closeCard', 'createVirtualCard', 'addToWallet', 'walletCode']);
    bank.accounts.and.returnValue(of([account()]));
    bank.cards.and.returnValue(of([card()]));
    bank.operations.and.returnValue(page([]));
    bank.news.and.returnValue(of([]));
    bank.pendingCodes.and.returnValue(of(new HttpResponse({ body: [], headers: new HttpHeaders() })));
    TestBed.configureTestingModule({
      imports: [DashboardComponent],
      providers: [
        { provide: CardholderService, useValue: bank },
        { provide: AuthService, useValue: { logout: jasmine.createSpy('logout') } },
        { provide: Router, useValue: { navigate: jasmine.createSpy('navigate') } }
      ]
    });
  });

  function open(): void {
    fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();
    fixture.detectChanges();
  }

  afterEach(() => fixture.destroy());

  it('affiche le solde disponible : comptes actifs moins les montants réservés', () => {
    bank.accounts.and.returnValue(of([account(), account({ balanceCents: 1000, reservedBalanceCents: 0 }),
      account({ balanceCents: 999900, status: 'BLOCKED' })]));
    open();
    expect(query('[data-testid="available"]').textContent!.replace(/\s/g, ' ')).toContain('115,50 MAD');
    expect(text()).toContain('20,00 MAD déjà mis de côté');
    expect(text()).toContain('4000 •••• •••• 7890');
  });

  it('dessine un sommet par paiement réussi, pas pour un refus', () => {
    bank.operations.and.returnValue(page([
      operation('3'), operation('2', { status: 'REFUSEE', declineCode: 'SOLDE_INSUFFISANT' }), operation('1')
    ]));
    open();
    const summits = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.summits button');
    expect(summits.length).toBe(2);
    expect(text()).toContain('Refusé : solde insuffisant');

    summits[0].click();
    fixture.detectChanges();
    expect(query('.caption').textContent!.replace(/\s/g, ' ')).toContain('459,00 MAD le 20 décembre, payé');
  });

  it('montre le code d’un paiement en attente', () => {
    bank.pendingCodes.and.returnValue(of(new HttpResponse({
      body: [{
        transactionId: 'tx', amountCents: 12000, currency: 'MAD', maskedPan: '400000******7890', otp: '482913',
        otpExpiresAt: new Date(Date.now() + 200_000).toISOString()
      }],
      headers: new HttpHeaders()
    })));
    open();
    expect(query('.code').textContent!.trim()).toBe('482913');
    expect(text()).toContain('Confirmez votre paiement de 120,00 MAD');
  });

  it('bloque une carte seulement après confirmation', () => {
    bank.blockCard.and.returnValue(of({ cardToken: 'opaque-card-token', status: 'BLOCKED', message: 'ok' }));
    open();
    query<HTMLButtonElement>('.link').click();
    fixture.detectChanges();
    expect(query<HTMLDialogElement>('dialog').open).toBeTrue();
    expect(bank.blockCard).not.toHaveBeenCalled();

    query<HTMLButtonElement>('.danger').click();
    fixture.detectChanges();
    expect(bank.blockCard).toHaveBeenCalledOnceWith('opaque-card-token');
    expect(query<HTMLDialogElement>('dialog').open).toBeFalse();
    expect(text()).toContain('La carte •••• 7890 est bloquée.');
  });

  it('ajoute les paiements plus anciens sans doublon', () => {
    const first = Array.from({ length: 20 }, (_, i) => operation(`p${i}`));
    bank.operations.and.returnValues(page(first, false), page([first[19], operation('ancien')]));
    open();
    query<HTMLButtonElement>('.more').click();
    fixture.detectChanges();
    expect(bank.operations).toHaveBeenCalledWith(1, 20);
    expect(fixture.componentInstance.operations().length).toBe(21);
  });

  it('banque injoignable : un message, pas un écran vide', () => {
    bank.accounts.and.returnValue(throwError(() => ({ status: 503 })));
    open();
    expect(text()).toContain('La banque ne répond pas');
  });

  describe('carte prépayée', () => {
    const prepaid = (values: Partial<Prepaid> = {}): CardholderCard => card({
      cardType: 'PREPAID',
      prepaid: { balanceCents: 30000, reservedBalanceCents: 0, level: 'ANONYMOUS', maxBalanceCents: 200000, accountAvailableCents: 90000, ...values }
    });
    const start = (values: Partial<Prepaid> = {}) => {
      bank.cards.and.returnValue(of([prepaid(values)]));
      open();
    };
    const click = (selector: string) => {
      query<HTMLButtonElement>(selector).click();
      fixture.detectChanges();
    };
    const ask = (amount: string) => {
      const input = query<HTMLInputElement>('#top-up');
      input.value = amount;
      input.dispatchEvent(new Event('input'));
      query('app-prepaid-dialog form').dispatchEvent(new Event('submit', { cancelable: true }));
      fixture.detectChanges();
    };

    it('montre son solde à part de celui des comptes', () => {
      start({ reservedBalanceCents: 5000 });
      expect(query('[data-testid="available"]').textContent!.replace(/\s/g, ' ')).toContain('105,50 MAD');
      expect(text()).toContain('et 250,00 MAD sur votre carte prépayée');
      expect(text()).toContain('50,00 MAD mis de côté');
      expect(text()).toContain('présentez une pièce d’identité');
    });

    it('recharge après relecture ; un second essai garde le même identifiant', () => {
      bank.topUp.and.returnValues(throwError(() => ({ status: 0 })), of({}));
      start();
      click('.refill');
      ask('160');
      expect(bank.topUp).not.toHaveBeenCalled();
      expect(text()).toContain('cent soixante dirhams');
      expect(text()).toContain('Il y aura460,00 MAD');

      click('app-prepaid-dialog .solid');
      expect(text()).toContain('ne sera comptée qu’une fois');
      click('app-prepaid-dialog .solid');
      const [first, second] = bank.topUp.calls.allArgs();
      expect(first[2]).toBe(16000);
      expect(second).toEqual(first);
      expect(text()).toContain('160,00 MAD versés sur la carte •••• 7890');
      expect(query('app-prepaid-dialog')).toBeNull();
      expect(bank.cards).toHaveBeenCalledTimes(2);
    });

    it('refuse un montant au-dessus du compte ou du plafond, sans appeler la banque', () => {
      start();
      click('.refill');
      ask('900,01');
      expect(text()).toContain('Votre compte ne dispose que de 900,00 MAD');
      click('app-prepaid-dialog .choices .btn');

      bank.cards.and.returnValue(of([prepaid({ balanceCents: 150000 })]));
      fixture.componentInstance.loadAll();
      fixture.detectChanges();
      click('.refill');
      ask('600');
      expect(text()).toContain('ne peut plus recevoir que 500,00 MAD');
      expect(bank.topUp).not.toHaveBeenCalled();
    });

    it('au-delà du plafond après un remboursement : plus de recharge, mais le solde reste juste', () => {
      start({ balanceCents: 210000 });
      click('.refill');
      expect(text()).toContain('Cette carte a atteint son plafond');
      expect(text()).toContain('2 100,00 MAD');
    });

    it('clôture et annonce l’argent rendu', () => {
      bank.closeCard.and.returnValue(of({}));
      start();
      click('.close-card');
      expect(text()).toContain('reviennent sur votre compte');
      expect(bank.closeCard).not.toHaveBeenCalled();
      click('app-prepaid-dialog .danger');
      expect(bank.closeCard).toHaveBeenCalledOnceWith('opaque-card-token');
      expect(text()).toContain('300,00 MAD sont revenus sur votre compte');
    });

    it('ne clôture pas pendant un paiement', () => {
      start({ reservedBalanceCents: 5000 });
      click('.close-card');
      expect(text()).toContain('encore en cours');
      expect(query('app-prepaid-dialog .danger')).toBeNull();
    });
  });

  it('carte virtuelle : montre ses limites, puis disparaît quand elle expire', () => {
    const virtual = (token: string, ms: number, merchantId: string | null = null) => card({
      cardToken: token, dailyLimitCents: null,
      virtualCard: { expiresAt: new Date(Date.now() + ms).toISOString(), maxAmountCents: 35000, merchantId }
    });
    bank.cards.and.returnValue(of([virtual('a', 6_110_000, 'M-0001'), virtual('b', -1000)]));
    open();
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.wallet app-bank-card').length).toBe(1);
    expect(text()).toContain('Elle vit encore 1 h 42 et peut payer 350,00 MAD en tout, seulement au Souk du Mellah.');
    expect(query('.phone')).toBeNull();
  });

  it('ouvre la création d’une carte virtuelle, sauf sans compte actif', () => {
    open();
    query<HTMLButtonElement>('.virtual .btn').click();
    fixture.detectChanges();
    expect(query('app-virtual-dialog')).not.toBeNull();
    fixture.destroy();

    bank.accounts.and.returnValue(of([account({ status: 'BLOCKED' })]));
    open();
    expect(query('.virtual')).toBeNull();
  });

  it('propose d’ajouter la carte au téléphone, pas si elle est bloquée', () => {
    open();
    expect(query('.phone').textContent).toContain('Ajouter au téléphone');
    query<HTMLButtonElement>('.phone').click();
    fixture.detectChanges();
    expect(query('app-phone-dialog')).not.toBeNull();
    fixture.destroy();

    bank.cards.and.returnValue(of([card({ status: 'BLOCKED', inWallet: true })]));
    open();
    expect(query('.phone')).toBeNull();
  });
});
