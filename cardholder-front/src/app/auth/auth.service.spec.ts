import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from './auth.service';

describe('AuthService', () => {
  let service: AuthService;
  let http: HttpTestingController;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    sessionStorage.clear();
  });

  it('stores a normal login JWT in memory', () => {
    service.login({ phoneNumber: '0600000000', password: 'Password1' }).subscribe();

    const request = http.expectOne('/api/auth/login');
    request.flush({
      userId: '11111111-1111-1111-1111-111111111111',
      role: 'CLIENT',
      passwordChangeRequired: false,
      token: 'header.payload.signature'
    });

    expect(service.token).not.toBeNull();
    expect(service.passwordChangeRequired).toBeFalse();
  });

  it('marks temporary-password login state', () => {
    service.login({ phoneNumber: '0600000000', password: 'Password1' }).subscribe();

    const request = http.expectOne('/api/auth/login');
    request.flush({
      userId: '11111111-1111-1111-1111-111111111111',
      role: 'CLIENT',
      passwordChangeRequired: true,
      token: 'header.payload.signature'
    });

    expect(service.passwordChangeRequired).toBeTrue();
  });

  /** Recharger la page : un nouveau service repart de la session de l'onglet. */
  const reload = () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    return TestBed.inject(AuthService);
  };
  const login = (secondsLeft: number) => {
    const token = `h.${btoa(JSON.stringify({ exp: Date.now() / 1000 + secondsLeft }))}.s`;
    service.login({ phoneNumber: '0600000000', password: 'Password1' }).subscribe();
    http.expectOne('/api/auth/login').flush({ userId: 'u', role: 'ADMIN', passwordChangeRequired: false, token });
    return token;
  };

  it('garde la session quand la page est rechargée', () => {
    const token = login(3600);
    const reloaded = reload();
    expect(reloaded.token).toBe(token);
    expect(reloaded.isAuthenticated).toBeTrue();
    expect(reloaded.home).toBe('/agence');
  });

  it('ne reprend ni une session expirée, ni une session fermée', () => {
    login(-10);
    expect(reload().token).toBeNull();
    service = TestBed.inject(AuthService);
    login(3600);
    service.logout();
    expect(reload().token).toBeNull();
  });

  it('clears the JWT on logout', () => {
    service.login({ phoneNumber: '0600000000', password: 'Password1' }).subscribe();
    http.expectOne('/api/auth/login').flush({
      userId: '11111111-1111-1111-1111-111111111111',
      role: 'CLIENT',
      passwordChangeRequired: false,
      token: 'header.payload.signature'
    });

    service.logout();

    expect(service.token).toBeNull();
  });
});
