import { HttpHeaders, HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { CardholderAccount, CardholderCard, CardholderOperation } from '../models/cardholder.model';
import { CardholderService } from '../services/cardholder.service';
import { DashboardComponent } from './dashboard.component';

const account = (values: Partial<CardholderAccount> = {}): CardholderAccount =>
  ({ balanceCents: 12550, reservedBalanceCents: 2000, currency: 'MAD', status: 'ACTIVE', ...values });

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
    bank = jasmine.createSpyObj('CardholderService', ['accounts', 'cards', 'operations', 'pendingCodes', 'blockCard']);
    bank.accounts.and.returnValue(of([account()]));
    bank.cards.and.returnValue(of([card()]));
    bank.operations.and.returnValue(page([]));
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
});
