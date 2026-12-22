import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { API_BASE_URL } from '../core/api-base-url';
import { AuthService } from './auth.service';
import { authInterceptor } from './auth.interceptor';

const GATEWAY = 'https://cartati-ensa.duckdns.org';

/** Configure l'interceptor avec une base API donnée et un JWT présent en mémoire. */
function setup(baseUrl: string) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: API_BASE_URL, useValue: baseUrl }
    ]
  });
  const http = TestBed.inject(HttpClient);
  const backend = TestBed.inject(HttpTestingController);
  const navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
  spyOnProperty(TestBed.inject(AuthService), 'token', 'get').and.returnValue('header.payload.signature');
  return { http, backend, navigate };
}

describe("authInterceptor — web (base relative)", () => {
  it('attache le JWT aux appels API et laisse le chemin relatif', () => {
    const { http, backend } = setup('');
    http.get('/api/v1/cardholder/cards').subscribe();
    const request = backend.expectOne('/api/v1/cardholder/cards');
    expect(request.request.headers.get('Authorization')).toBe('Bearer header.payload.signature');
    request.flush([]);
    backend.verify();
  });

  it("n'attache pas le JWT à une destination hors API", () => {
    const { http, backend } = setup('');
    http.get('https://tiers.example/widget.json').subscribe();
    const request = backend.expectOne('https://tiers.example/widget.json');
    expect(request.request.headers.has('Authorization')).toBeFalse();
    request.flush({});
    backend.verify();
  });

  it('401 hors /api/auth/ : déconnexion et retour à la connexion', () => {
    const { http, backend, navigate } = setup('');
    http.get('/api/v1/cardholder/cards').subscribe({ error: () => undefined });
    backend.expectOne('/api/v1/cardholder/cards').flush({}, { status: 401, statusText: 'x' });
    expect(navigate).toHaveBeenCalledOnceWith(['/login'], { queryParams: { sessionExpired: 'true' } });
    backend.verify();
  });

  it('401 de /api/auth/ : pas de déconnexion (message sur l’écran)', () => {
    const { http, backend, navigate } = setup('');
    http.post('/api/auth/login', {}).subscribe({ error: () => undefined });
    backend.expectOne('/api/auth/login').flush({}, { status: 401, statusText: 'x' });
    expect(navigate).not.toHaveBeenCalled();
    backend.verify();
  });
});

describe("authInterceptor — mobile (base absolue Gateway)", () => {
  it('réécrit le chemin relatif vers la Gateway HTTPS et attache le JWT', () => {
    const { http, backend } = setup(GATEWAY);
    http.get('/api/v1/cardholder/cards').subscribe();
    const request = backend.expectOne(`${GATEWAY}/api/v1/cardholder/cards`);
    expect(request.request.headers.get('Authorization')).toBe('Bearer header.payload.signature');
    request.flush([]);
    backend.verify();
  });

  it("ne réécrit ni n'authentifie un chemin non-API (ex. asset local)", () => {
    const { http, backend } = setup(GATEWAY);
    http.get('/assets/logo.svg').subscribe();
    const request = backend.expectOne('/assets/logo.svg');
    expect(request.request.headers.has('Authorization')).toBeFalse();
    request.flush('<svg/>');
    backend.verify();
  });

  it('401 hors /api/auth/ avec base absolue : déconnexion et retour à la connexion', () => {
    const { http, backend, navigate } = setup(GATEWAY);
    http.get('/api/v1/cardholder/cards').subscribe({ error: () => undefined });
    backend.expectOne(`${GATEWAY}/api/v1/cardholder/cards`).flush({}, { status: 401, statusText: 'x' });
    expect(navigate).toHaveBeenCalledOnceWith(['/login'], { queryParams: { sessionExpired: 'true' } });
    backend.verify();
  });

  it('401 de /api/auth/ avec base absolue : pas de déconnexion', () => {
    const { http, backend, navigate } = setup(GATEWAY);
    http.post('/api/auth/login', {}).subscribe({ error: () => undefined });
    backend.expectOne(`${GATEWAY}/api/auth/login`).flush({}, { status: 401, statusText: 'x' });
    expect(navigate).not.toHaveBeenCalled();
    backend.verify();
  });
});
