import { bootstrapApplication } from '@angular/platform-browser';
import { mobileAppConfig } from './app/app.config.mobile';
import { AppComponent } from './app/app.component';

// Point d'entrée du build mobile (Capacitor). Même AppComponent que le web ; seule la configuration
// diffère (Ionic + base API absolue). Le web garde son main.ts inchangé.
bootstrapApplication(AppComponent, mobileAppConfig)
  .catch((err) => console.error(err));
