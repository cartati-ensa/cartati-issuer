import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from './auth.service';

describe('AuthService', () => {
  let service: AuthService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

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
