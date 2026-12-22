import type { CapacitorConfig } from '@capacitor/cli';

// Enveloppe Capacitor de l'application porteur (CFL-56). webDir pointe vers le build mobile Angular
// (ng build --configuration mobile), base relative, qui vise la Gateway HTTPS via environment.mobile.ts.
const config: CapacitorConfig = {
  appId: 'ma.cartati.cardholder',
  appName: 'Atlas Banque',
  webDir: 'dist/cardholder-mobile/browser',
  server: {
    androidScheme: 'https'
  }
};

export default config;
