import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

/** Accès à une page réservée au personnel, ou réservée aux clients. L'autre public est renvoyé chez lui. */
const signedIn = (staff: boolean): CanActivateFn => () => {
  const auth = inject(AuthService);
  const router = inject(Router);

  if (!auth.isAuthenticated) {
    return router.createUrlTree(['/login']);
  }
  if (auth.passwordChangeRequired) {
    return router.createUrlTree(['/change-password']);
  }
  return auth.isStaff === staff ? true : router.createUrlTree([auth.home]);
};

export const authGuard = signedIn(false);
export const staffGuard = signedIn(true);

export const temporaryPasswordGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);

  if (!auth.isAuthenticated) {
    return router.createUrlTree(['/login']);
  }
  return auth.passwordChangeRequired ? true : router.createUrlTree([auth.home]);
};
