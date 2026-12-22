import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { CardholderService } from '../services/cardholder.service';
import { authInterceptor } from './auth.interceptor';
import { ChangePasswordComponent } from './change-password/change-password.component';
import { LoginComponent } from './login/login.component';

describe("Messages d'erreur de l'application porteur", () => {
  let http: HttpTestingController;
  let navigate: jasmine.Spy;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()]
    });
    http = TestBed.inject(HttpTestingController);
    navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
  });

  afterEach(() => http.verify());

  function loginError(status: number, code?: string): string {
    const login = TestBed.createComponent(LoginComponent).componentInstance;
    login.form.setValue({ phoneNumber: '06 11 22 33 44', password: 'Password12' });
    login.submit();
    const request = http.expectOne('/api/auth/login');
    expect(request.request.body.phoneNumber).toBe('0611223344');
    request.flush({ code }, { status, statusText: 'x' });
    return login.errorMessage;
  }

  it('distingue mauvais mot de passe, compte bloqué et panne', () => {
    expect(loginError(401, 'INVALID_CREDENTIALS')).toContain('incorrect');
    expect(loginError(403, 'ACCOUNT_BLOCKED')).toContain('bloqué');
    expect(loginError(503)).toContain('ne répond pas');
    expect(navigate).not.toHaveBeenCalled();
  });

  function change(status: number, code?: string): ChangePasswordComponent {
    const page = TestBed.createComponent(ChangePasswordComponent).componentInstance;
    page.form.setValue({ currentPassword: 'Provisoire1', newPassword: 'NouveauPasse2026' });
    page.submit();
    http.expectOne('/api/auth/change-password').flush({ code }, { status, statusText: 'x' });
    return page;
  }

  it('mot de passe actuel incorrect : message sur place, pas de déconnexion', () => {
    expect(change(401, 'INVALID_CREDENTIALS').errorMessage).toBe('Mot de passe actuel incorrect.');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('jeton expiré : retour à la connexion avec explication', () => {
    change(401);
    expect(navigate).toHaveBeenCalledOnceWith(['/login'], { queryParams: { sessionExpired: 'true' } });
  });

  it('client sans compte : liste vide et non une erreur', () => {
    let accounts: unknown;
    TestBed.inject(CardholderService).accounts().subscribe((value) => (accounts = value));
    http.expectOne('/api/v1/cardholder/accounts/me').flush({}, { status: 404, statusText: 'x' });
    expect(accounts).toEqual([]);
  });
});
