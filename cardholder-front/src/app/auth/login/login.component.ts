import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { AuthService } from '../auth.service';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule],
  templateUrl: './login.component.html',
  styleUrl: './login.component.scss'
})
export class LoginComponent {
  readonly form;
  submitting = false;
  errorMessage = '';
  infoMessage = '';

  constructor(
    private readonly fb: FormBuilder,
    private readonly auth: AuthService,
    private readonly router: Router,
    route: ActivatedRoute
  ) {
    const params = route.snapshot.queryParamMap;
    if (params.has('passwordChanged')) {
      this.infoMessage = 'Mot de passe modifié. Connectez-vous avec le nouveau.';
    } else if (params.has('sessionExpired')) {
      this.infoMessage = 'Votre session a expiré, reconnectez-vous.';
    }
    this.form = this.fb.nonNullable.group({
      phoneNumber: ['', [Validators.required]],
      password: ['', [Validators.required]]
    });
  }

  submit(): void {
    if (this.form.invalid || this.submitting) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting = true;
    this.errorMessage = '';
    this.infoMessage = '';
    const { phoneNumber, password } = this.form.getRawValue();
    this.auth.login({ phoneNumber: phoneNumber.replace(/\s/g, ''), password }).subscribe({
      next: (response) => {
        this.submitting = false;
        if (response.role !== 'CLIENT') {
          this.auth.logout();
          this.errorMessage = 'Cette application est réservée aux clients de la banque.';
          return;
        }
        void this.router.navigate([response.passwordChangeRequired ? '/change-password' : '/']);
      },
      error: (error) => {
        this.submitting = false;
        this.errorMessage = this.messageFor(error);
      }
    });
  }

  /** La vraie cause : un compte bloqué ou une panne n'est pas un mauvais mot de passe. */
  private messageFor(error: HttpErrorResponse): string {
    if (error.status === 429) {
      return 'Trop de tentatives. Réessayez dans une minute.';
    }
    if (error.status === 403 && error.error?.code === 'ACCOUNT_BLOCKED') {
      return 'Votre compte est bloqué. Contactez votre agence.';
    }
    if (error.status === 400 || error.status === 401) {
      return 'Téléphone ou mot de passe incorrect. Après 5 erreurs, le compte est bloqué.';
    }
    return 'La banque ne répond pas. Réessayez dans un instant.';
  }
}
