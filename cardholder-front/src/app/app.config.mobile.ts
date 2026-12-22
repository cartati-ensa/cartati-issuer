import { ApplicationConfig, mergeApplicationConfig } from '@angular/core';
import { provideIonicAngular } from '@ionic/angular/standalone';
import { appConfig } from './app.config';

/**
 * Configuration mobile : la configuration web commune + l'initialisation d'Ionic pour le conteneur
 * Capacitor. Les écrans Atlas et les routes restent inchangés ; Ionic n'existe que dans ce chemin de
 * build (main.mobile.ts), jamais dans le build web /banque/. La base API absolue vient de
 * environment.mobile.ts via le provider API_BASE_URL d'appConfig (fileReplacements au build mobile).
 */
export const mobileAppConfig: ApplicationConfig = mergeApplicationConfig(appConfig, {
  providers: [provideIonicAngular({ mode: 'md' })]
});
