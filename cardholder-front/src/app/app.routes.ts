import { Routes } from '@angular/router';
import { authGuard, staffGuard, temporaryPasswordGuard } from './auth/auth.guard';
import { LoginComponent } from './auth/login/login.component';
import { ChangePasswordComponent } from './auth/change-password/change-password.component';
import { DashboardComponent } from './dashboard/dashboard.component';

export const routes: Routes = [
  { path: 'login', component: LoginComponent },
  { path: 'change-password', component: ChangePasswordComponent, canActivate: [temporaryPasswordGuard] },
  { path: '', component: DashboardComponent, canActivate: [authGuard] },
  // Chargé à la demande : un client ne télécharge jamais les écrans du personnel
  {
    path: 'agence',
    loadComponent: () => import('./agency/agency.component').then((m) => m.AgencyComponent),
    canActivate: [staffGuard]
  },
  { path: '**', redirectTo: '' }
];
