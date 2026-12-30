import { ComponentFixture, TestBed, fakeAsync, tick } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { PaymentNews } from '../models/cardholder.model';
import { CardholderService } from '../services/cardholder.service';
import { NewsComponent } from './news.component';

const item = (id: string, values: Partial<PaymentNews> = {}): PaymentNews => ({
  id, type: 'AUTORISEE', transactionId: 't-' + id, declineCode: null, amountCents: 8900, currency: 'MAD',
  maskedPan: '400000******7890', occurredAt: new Date(Date.now() - 120_000).toISOString(), ...values
});

describe('NewsComponent', () => {
  let bank: jasmine.SpyObj<CardholderService>;
  let fixture: ComponentFixture<NewsComponent>;
  const root = () => fixture.nativeElement as HTMLElement;
  const text = () => root().textContent!.replace(/\s+/g, ' ');
  const button = (label: string) =>
    Array.from(root().querySelectorAll('button')).find((candidate) => candidate.textContent!.includes(label))!;

  beforeEach(() => {
    localStorage.clear();
    bank = jasmine.createSpyObj('CardholderService', ['news']);
    TestBed.configureTestingModule({ imports: [NewsComponent], providers: [{ provide: CardholderService, useValue: bank }] });
  });
  afterEach(() => { fixture.destroy(); localStorage.clear(); });

  function open(news: PaymentNews[]): void {
    bank.news.and.returnValue(of(news));
    fixture = TestBed.createComponent(NewsComponent);
    fixture.detectChanges();
  }

  it('montre la dernière nouvelle, puis les autres à la demande', () => {
    open([item('b', { type: 'REMBOURSEMENT', amountCents: 1600 }),
      item('a', { type: 'REFUSEE', declineCode: 'SOLDE_INSUFFISANT' })]);
    expect(root().querySelectorAll('li').length).toBe(1);
    expect(text()).toContain('16,00 MAD vous ont été remboursés');
    expect(text()).toContain('Carte •••• 7890, il y a 2 min');

    button('Voir l’autre').click();
    fixture.detectChanges();
    expect(text()).toContain('Paiement de 89,00 MAD refusé : solde insuffisant');
  });

  it('ne montre plus une nouvelle lue, même après un rechargement', () => {
    const news = [item('a')];
    open(news);
    button('C’est lu').click();
    fixture.detectChanges();
    expect(root().querySelector('section')).toBeNull();
    fixture.destroy();
    open(news);
    expect(root().querySelector('section')).toBeNull();
  });

  it('prévient le tableau de bord quand une nouvelle arrive, pas au premier chargement', fakeAsync(() => {
    open([item('a')]);
    const arrived = jasmine.createSpy('arrived');
    fixture.componentInstance.arrived.subscribe(arrived);
    tick(6000);
    expect(arrived).not.toHaveBeenCalled();

    bank.news.and.returnValue(of([item('b', { type: 'ANNULEE' }), item('a')]));
    tick(6000);
    fixture.detectChanges();
    expect(arrived).toHaveBeenCalledTimes(1);
    expect(text()).toContain('annulé, l’argent est de nouveau disponible');
    fixture.destroy();
  }));

  it('reste discret si la banque ne répond pas, ou si la nouvelle date de la veille', () => {
    bank.news.and.returnValue(throwError(() => new Error('503')));
    fixture = TestBed.createComponent(NewsComponent);
    fixture.detectChanges();
    expect(root().querySelector('section')).toBeNull();
    fixture.destroy();
    open([item('a', { occurredAt: new Date(Date.now() - 30 * 3600_000).toISOString() })]);
    expect(root().querySelector('section')).toBeNull();
  });
});
