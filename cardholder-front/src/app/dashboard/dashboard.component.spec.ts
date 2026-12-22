import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { of } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { CardholderService } from '../services/cardholder.service';
import { DashboardComponent } from './dashboard.component';

describe('DashboardComponent', () => {
  it('loads accounts, cards and operations', () => {
    const cardholder = {
      accounts: () => of([{ balanceCents: 12550, reservedBalanceCents: 2000, currency: 'MAD', status: 'ACTIVE' }]),
      cards: () => of([{
        cardToken: 'opaque-card-token',
        maskedPan: '400000******7890',
        expiryMonth: 12,
        expiryYear: 2030,
        status: 'ACTIVE',
        cardType: 'DEBIT',
        dailyLimitCents: 50000,
        monthlyLimitCents: 300000
      }]),
      operations: () => of({ content: [], number: 0, size: 20, totalElements: 0, totalPages: 0, first: true, last: true }),
      blockCard: () => of({ cardToken: 'opaque-card-token', status: 'BLOCKED', message: 'ok' })
    };

    TestBed.configureTestingModule({
      imports: [DashboardComponent],
      providers: [
        { provide: CardholderService, useValue: cardholder },
        { provide: AuthService, useValue: { logout: jasmine.createSpy('logout') } },
        { provide: Router, useValue: { navigate: jasmine.createSpy('navigate') } }
      ]
    });

    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();

    expect(fixture.componentInstance.accounts.length).toBe(1);
    expect(fixture.componentInstance.cards.length).toBe(1);
    expect(fixture.componentInstance.operations?.content).toEqual([]);

    // 125,50 au compte, 20,00 réservés : 105,50 disponibles
    const text = (fixture.nativeElement as HTMLElement).querySelector('.account-card')!.textContent!;
    expect(text.replace(/\s/g, ' ')).toMatch(/Solde disponible\s*105,50/);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('4000 •••• 7890');
  });
});
