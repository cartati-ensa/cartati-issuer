import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed, fakeAsync, tick } from '@angular/core/testing';
import { Router } from '@angular/router';
import { AuthService } from '../auth/auth.service';
import { BankUser, ClientAccount, Discrepancy, SettlementReport } from '../models/agency.model';
import { toCents } from '../shared/money';
import { AgencyComponent } from './agency.component';
import { byDay, tilesOf } from './gaps.component';

const user = (values: Partial<BankUser> = {}): BankUser => ({
  id: 'c1', phoneNumber: '0612345678', firstName: 'Yasmine', lastName: 'Tazi', email: null, role: 'CLIENT',
  status: 'ACTIVE', mustChangePassword: false, createdAt: '2026-12-01T10:00:00Z', ...values
});

const account = (): ClientAccount => ({
  account: { accountNumber: 'ATLAS-000000000001', balanceCents: 150000, reservedBalanceCents: 0, status: 'ACTIVE' },
  cards: []
});

const issued = {
  cardToken: 't1', pan: '4000001234561396', cvv: '123', maskedPan: '400000******1396', expiryMonth: 12,
  expiryYear: 2030, cardType: 'DEBIT', status: 'ACTIVE', dailyLimitCents: 500000, monthlyLimitCents: 2000000
};

describe('Espace Agence', () => {
  let fixture: ComponentFixture<AgencyComponent>;
  let http: HttpTestingController;
  let logout: jasmine.Spy;

  const page = () => fixture.nativeElement as HTMLElement;
  const text = () => page().textContent!.replace(/\s+/g, ' ');
  const query = <T extends HTMLElement>(selector: string) => page().querySelector<T>(selector)!;
  const type = (selector: string, value: string) => {
    const input = query<HTMLInputElement>(selector);
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const submit = (selector: string) => {
    query(selector).dispatchEvent(new Event('submit', { cancelable: true }));
    fixture.detectChanges();
  };

  function start(role: 'ADMIN' | 'AGENT', fault: string | null = null): void {
    logout = jasmine.createSpy('logout');
    TestBed.configureTestingModule({
      imports: [AgencyComponent],
      providers: [
        provideHttpClient(), provideHttpClientTesting(),
        { provide: AuthService, useValue: { role, logout } },
        { provide: Router, useValue: { navigate: jasmine.createSpy('navigate') } }
      ]
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AgencyComponent);
    fixture.detectChanges();
    http.expectOne('/api/users/me').flush(user({ id: 'me', firstName: 'Nadia', role }));
    if (role === 'ADMIN') {
      http.expectOne('/api/v1/admin/failure-mode').flush({ mode: fault });
    }
    tick(250);
    fixture.detectChanges();
  }

  function openFile(client = user(), accounts: ClientAccount[] = [account()]): void {
    type('#search', 'tazi');
    tick(250);
    http.expectOne('/api/users/clients?q=tazi').flush([client]);
    fixture.detectChanges();
    query('.results button').click();
    fixture.detectChanges();
    http.expectOne('/api/issuer/accounts?ownerUserId=c1').flush(accounts);
    tick(250);
    fixture.detectChanges();
  }

  // « ?. » : les tests sont mélangés, et le premier peut ne pas ouvrir l’agence
  afterEach(() => http?.verify());

  it('ne montre les accès qu’à l’administrateur', fakeAsync(() => {
    start('AGENT');
    expect(text()).toContain('Nadia');
    expect(query('nav')).toBeNull();
  }));

  it('attend trois caractères avant de chercher', fakeAsync(() => {
    start('AGENT');
    type('#search', 'ta');
    tick(250);
    http.expectNone(() => true);
    expect(text()).toContain('la recherche commence');
  }));

  it('émet une carte et montre le numéro complet et le CVV jusqu’à la remise', fakeAsync(() => {
    start('AGENT');
    openFile();
    query('.slot').click();
    fixture.detectChanges();
    submit('form.sheet');
    http.expectNone('/api/issuer/cards'); // rien ne part avant la relecture
    expect(text()).toContain('cinq mille dirhams');
    expect(text()).toContain('vingt mille dirhams');
    query('app-check-sums .solid').click();
    const request = http.expectOne('/api/issuer/cards');
    expect(request.request.body).toEqual({
      accountNumber: 'ATLAS-000000000001', cardType: 'DEBIT', dailyLimitCents: 500000, monthlyLimitCents: 2000000
    });
    request.flush(issued);
    http.expectOne('/api/issuer/accounts?ownerUserId=c1').flush([account()]);
    fixture.detectChanges();
    expect(text()).toContain('4000 0012 3456 1396');
    expect(text()).toContain('123');

    // Partir maintenant perdrait la carte : il faut le demander deux fois
    query('.logout').click();
    fixture.detectChanges();
    expect(logout).not.toHaveBeenCalled();
    expect(text()).toContain('Il reste quelque chose à remettre');

    query('app-handover .solid').click();
    fixture.detectChanges();
    expect(text()).not.toContain('4000 0012 3456 1396');
    query('.logout').click();
    expect(logout).toHaveBeenCalled();
  }));

  it('bloque une carte perdue, après confirmation', fakeAsync(() => {
    start('AGENT');
    openFile(user(), [{ ...account(), cards: [issued as never] }]);
    query('.lost').click();
    fixture.detectChanges();
    http.expectNone('/api/issuer/cards/t1/block');
    query('.cards .danger').click();
    http.expectOne({ method: 'POST', url: '/api/issuer/cards/t1/block' }).flush({ status: 'BLOCKED' });
    http.expectOne('/api/issuer/accounts?ownerUserId=c1')
      .flush([{ ...account(), cards: [{ ...issued, status: 'BLOCKED' }] }]);
    fixture.detectChanges();
    expect(text()).toContain('La carte •••• 1396 est bloquée');
    expect(query('.lost')).toBeNull();
  }));

  it('relève le plafond d’une carte prépayée une fois la pièce d’identité vue', fakeAsync(() => {
    const card = (level: string, maxBalanceCents: number) => ({
      ...issued, cardType: 'PREPAID',
      prepaid: { balanceCents: 0, reservedBalanceCents: 0, level, maxBalanceCents, accountAvailableCents: 150000 }
    });
    start('AGENT');
    openFile(user(), [{ ...account(), cards: [card('ANONYMOUS', 200000) as never] }]);
    expect(text()).toContain('Porteur anonyme, plafond de 2 000,00 MAD');
    query('.verify').click();
    fixture.detectChanges();
    http.expectNone('/api/issuer/cards/t1/verify');
    query('.cards .solid').click();
    const request = http.expectOne({ method: 'PUT', url: '/api/issuer/cards/t1/verify' });
    expect(request.request.body).toEqual({ ownerUserId: 'c1' });
    request.flush({});
    http.expectOne('/api/issuer/accounts?ownerUserId=c1')
      .flush([{ ...account(), cards: [card('VERIFIED', 2000000)] }]);
    fixture.detectChanges();
    expect(text()).toContain('Identité vérifiée, plafond de 20 000,00 MAD');
    expect(query('.verify')).toBeNull();
  }));

  it('refuse un plafond du jour plus haut que celui du mois, sans appeler la banque', fakeAsync(() => {
    start('AGENT');
    openFile();
    query('.slot').click();
    fixture.detectChanges();
    type('#daily', '30000');
    submit('form.sheet');
    http.expectNone('/api/issuer/cards');
    expect(text()).toContain('Celui du jour ne dépasse pas celui du mois');
  }));

  it('propose un premier compte à un client qui n’en a pas, avec un dépôt en centimes', fakeAsync(() => {
    start('AGENT');
    openFile(user(), []);
    type('#deposit', '15 000');
    submit('form.sheet');
    expect(text()).toContain('quinze mille dirhams');
    query('app-check-sums .btn:not(.solid)').click(); // un zéro de trop : on corrige, la saisie est restée
    fixture.detectChanges();
    http.expectNone('/api/issuer/accounts');
    type('#deposit', '1 500,50');
    submit('form.sheet');
    expect(text()).toContain('mille cinq cents dirhams et cinquante centimes');
    query('app-check-sums .solid').click();
    const request = http.expectOne('/api/issuer/accounts');
    expect(request.request.body.initialBalanceCents).toBe(150050);
    expect(request.request.body.ownerUserId).toBe('c1');
    expect(request.request.body.accountNumber).toBeUndefined();
    request.flush({ accountNumber: 'ATLAS-000000000001' });
    http.expectOne('/api/issuer/accounts?ownerUserId=c1').flush([account()]);
    fixture.detectChanges();
    expect(query('#daily')).not.toBeNull();
  }));

  it('un agent voit qu’un client est bloqué mais ne peut pas le débloquer', fakeAsync(() => {
    start('AGENT');
    openFile(user({ status: 'BLOCKED' }));
    expect(text()).toContain('Un administrateur peut le débloquer');
    expect(query('.person button')).toBeNull();
  }));

  it('l’administrateur débloque un accès depuis la liste, jamais le sien', fakeAsync(() => {
    start('ADMIN');
    query('nav button:nth-child(2)').click();
    fixture.detectChanges();
    tick(200);
    http.expectOne((request) => request.url === '/api/users')
      .flush({ content: [user({ status: 'BLOCKED' }), user({ id: 'me', role: 'ADMIN' })], page: { number: 0, size: 20, totalElements: 2, totalPages: 1 } });
    fixture.detectChanges();
    expect(text()).toContain('2 personnes');
    expect(query('.more')).toBeNull();
    expect(query('li:nth-child(2)').textContent).toContain('Vous');
    expect(query('li:nth-child(2) button')).toBeNull();

    query('li:first-child button').click();
    http.expectOne({ method: 'PATCH', url: '/api/users/c1/unblock' }).flush(user());
    fixture.detectChanges();
    expect(text()).toContain('peut de nouveau se connecter');
  }));

  it('mot de passe oublié : le provisoire s’affiche, avec l’endroit où l’utiliser', fakeAsync(() => {
    start('ADMIN');
    query('nav button:nth-child(2)').click();
    fixture.detectChanges();
    tick(200);
    const merchant = user({ role: 'MERCHANT' });
    http.expectOne((request) => request.url === '/api/users')
      .flush({ content: [merchant], page: { number: 0, size: 20, totalElements: 21, totalPages: 2 } });
    fixture.detectChanges();
    expect(text()).toContain('21 personnes');
    expect(query('.more')).not.toBeNull();
    query('.calm').click();
    fixture.detectChanges();
    http.expectNone('/api/users/c1/reset-password'); // rien ne part avant la confirmation
    query('dialog .solid').click();
    http.expectOne({ method: 'POST', url: '/api/users/c1/reset-password' })
      .flush({ user: { ...merchant, mustChangePassword: true }, temporaryPassword: 'Kd7mPq2xWn4T' });
    fixture.detectChanges();
    expect(text()).toContain('Kd7mPq2xWn4T');
    expect(text()).toContain('espace commerçant de la boutique');
  }));

  it('déclenche une panne, la signale partout, puis l’arrête', fakeAsync(() => {
    start('ADMIN');
    expect(query('.alarm')).toBeNull();
    query('nav button:nth-child(3)').click();
    http.expectOne({ method: 'GET', url: '/api/v1/admin/failure-mode' }).flush({ mode: null });
    fixture.detectChanges();
    query('app-faults li .btn').click();
    http.expectOne({ method: 'PUT', url: '/api/v1/admin/failure-mode?mode=BANQUE_LENTE' }).flush('Mode panne activé');
    fixture.detectChanges();
    query('nav button:nth-child(1)').click();
    fixture.detectChanges();
    tick(250);
    expect(query('.alarm').textContent).toContain('La banque est lente');
    query('.alarm .btn').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/admin/failure-mode' }).flush('Mode panne désactivé');
    fixture.detectChanges();
    expect(query('.alarm')).toBeNull();
  }));

  it('une panne oubliée se voit dès la connexion', fakeAsync(() => {
    start('ADMIN', 'REPONSE_PERDUE');
    expect(query('.alarm').textContent).toContain('La réponse se perd');
  }));

  it('lit les montants saisis en dirhams', () => {
    expect(toCents('1 500,5')).toBe(150050);
    expect(toCents('20')).toBe(2000);
    expect(toCents('19.99')).toBe(1999);
    expect(toCents('abc')).toBeNull();
    expect(toCents('-5')).toBeNull();
    expect(toCents('1,234')).toBeNull();
  });

  const report = (values: Partial<SettlementReport> = {}): SettlementReport => ({
    fileId: 'f1', filename: 'CARTATI_SETTLEMENT_issuer-service_20261222_001.csv', issuerId: 'issuer-service',
    settlementDate: '2026-12-22', sequenceNumber: 1, validationStatus: 'VALID', validationError: null,
    matchingCount: 3, discrepancyCount: 0, captureCount: 3, captureTotal: 45000, refundCount: 0, refundTotal: 0,
    latestValid: true, discrepancies: [], ...values
  });
  const gap = (values: Partial<Discrepancy> = {}): Discrepancy => ({
    transactionId: 'tx-1', refundId: null, movementType: 'CAPTURE', discrepancyType: 'MISSING_AT_ISSUER',
    expectedAmount: null, receivedAmount: 12000, expectedStatus: null, receivedStatus: 'CAPTUREE', ...values
  });

  it('montre le trou laissé par un paiement que la banque n’a pas', fakeAsync(() => {
    start('ADMIN');
    query('nav button:nth-child(4)').click();
    fixture.detectChanges();
    http.expectOne('/api/v1/reconciliation/files?size=60').flush({ content: [
      report({ settlementDate: '2026-12-23', discrepancies: [gap()] }), report()
    ] });
    fixture.detectChanges();
    expect(text()).toContain('1 écart');
    expect(text()).toContain('Le switch a compté ce paiement, la banque ne l’a pas.');
    expect(page().querySelectorAll('.mosaic svg').length).toBe(4);
    expect(page().querySelectorAll('.mosaic .hole').length).toBe(1);

    query('app-gaps nav li:nth-child(2) button').click();
    fixture.detectChanges();
    expect(query('.verdict').textContent).toContain('Tout concorde');
    expect(page().querySelectorAll('.mosaic .hole').length).toBe(0);
  }));

  it('garde une ligne par journée : dernier fichier accepté, et refus d’un fichier plus récent', () => {
    const [day] = byDay([
      report({ sequenceNumber: 3, validationStatus: 'FAILED_VALIDATION', validationError: 'total faux', latestValid: false }),
      report({ sequenceNumber: 2 }),
      report({ sequenceNumber: 1, latestValid: false })
    ]);
    expect(day.report!.sequenceNumber).toBe(2);
    expect(day.refusal).toBe('total faux');
  });

  it('ne cache jamais un écart, même sur une grosse journée', () => {
    const tiles = tilesOf(report({ matchingCount: 5000, discrepancies: [gap(), gap({ discrepancyType: 'AMOUNT_MISMATCH' })] }));
    expect(tiles.length).toBe(120);
    expect(tiles.filter((tile) => tile !== 'ok')).toEqual(['hole', 'cracked']);
    expect(tilesOf(report({ matchingCount: 0, discrepancies: Array(130).fill(gap()) })).every((tile) => tile === 'hole')).toBeTrue();
  });
});
