import { InjectionToken } from '@angular/core';

/**
 * Racine des appels API, centralisée en un seul endroit plutôt que dispersée.
 * Vide sur le web (chemins relatifs /api/... routés par le Nginx de la VM) ; URL absolue de la
 * Gateway HTTPS sur mobile. La valeur par défaut vide reproduit le comportement web, ce qui évite
 * de configurer le token dans les tests qui n'en ont pas besoin.
 */
export const API_BASE_URL = new InjectionToken<string>('API_BASE_URL', {
  providedIn: 'root',
  factory: () => ''
});

/**
 * Chemin /api/... d'une requête si (et seulement si) elle vise notre Gateway, sinon null.
 * Sert à la fois à n'attacher le JWT qu'à l'API et à reconnaître /api/auth/ quelle que soit la base
 * (relative sur le web, absolue sur mobile).
 */
export function apiPathOf(url: string, baseUrl: string): string | null {
  if (url.startsWith('/api/')) {
    return url;
  }
  if (baseUrl && url.startsWith(`${baseUrl}/api/`)) {
    return url.slice(baseUrl.length);
  }
  return null;
}
