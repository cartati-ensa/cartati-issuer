import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { AuthService } from './auth.service';
import { API_BASE_URL, apiPathOf } from '../core/api-base-url';

export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  const baseUrl = inject(API_BASE_URL);

  // Chemin /api/... seulement si la requête vise notre Gateway (relative sur le web, absolue sur mobile).
  const apiPath = apiPathOf(request.url, baseUrl);

  let outgoing = request;
  if (apiPath !== null) {
    // Mobile : la page vient du conteneur natif, on préfixe les chemins relatifs par la Gateway HTTPS.
    if (baseUrl && request.url.startsWith('/api/')) {
      outgoing = outgoing.clone({ url: `${baseUrl}${request.url}` });
    }
    // Le JWT ne part que vers l'API, jamais vers une autre destination (conteneur natif, tiers…).
    const token = auth.token;
    if (token) {
      outgoing = outgoing.clone({ setHeaders: { Authorization: `Bearer ${token}` } });
    }
  }

  return next(outgoing).pipe(
    catchError((error) => {
      // Un 401 de /api/auth/ veut dire « mot de passe incorrect » : l'écran concerné affiche le message.
      // Ailleurs sur l'API, le jeton a expiré : retour à la connexion avec l'explication.
      if (error.status === 401 && apiPath !== null && !apiPath.startsWith('/api/auth/')) {
        auth.logout();
        void router.navigate(['/login'], { queryParams: { sessionExpired: 'true' } });
      }
      return throwError(() => error);
    })
  );
};
