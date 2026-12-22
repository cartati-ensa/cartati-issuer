/**
 * Configuration web (par défaut). L'application est servie sous /banque/ et appelle la Gateway
 * par des chemins relatifs /api/... : le Nginx de la VM les route. Base vide = chemins relatifs,
 * comportement historique inchangé.
 */
export const environment = {
  production: false,
  apiBaseUrl: ''
};
