/**
 * Configuration mobile (Capacitor). La page est chargée depuis le conteneur natif
 * (capacitor://localhost) : un chemin relatif /api/... ne viserait pas la VM mais le conteneur.
 * On vise donc la Gateway en HTTPS — la même que celle qui publie /banque/ et /api/ sur la VM.
 *
 * Remplace environment.ts au build mobile (fileReplacements de la configuration « mobile »).
 * À coordonner avec A si la politique CORS de la Gateway doit autoriser l'origine du conteneur.
 */
export const environment = {
  production: true,
  apiBaseUrl: 'https://cartati-ensa.duckdns.org'
};
