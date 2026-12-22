import { CommonModule } from '@angular/common';
import { Component } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService } from '../auth.service';

@Component({
  selector: 'app-change-password',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule],
  templateUrl: './change-password.component.html',
  styleUrl: './change-password.component.scss'
})
export class ChangePasswordComponent {
  readonly form;
  submitting = false;
  errorMessage = '';

  constructor(
    private readonly fb: FormBuilder,
    private readonly auth: AuthService,
    private readonly router: Router
  ) {
    this.form = this.fb.nonNullable.group({
      currentPassword: ['', [Validators.required]],
      newPassword: ['', [
        Validators.required,
        Validators.minLength(10),
        Validators.maxLength(64),
        Validators.pattern(/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).+$/)
      ]]
    });
  }

  submit(): void {
    if (this.form.invalid || this.submitting) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting = true;
    this.errorMessage = '';
    this.auth.changePassword(this.form.getRawValue()).subscribe({
      next: () => {
        this.auth.logout();
        void this.router.navigate(['/login'], { queryParams: { passwordChanged: 'true' } });
      },
      error: (error) => {
        this.submitting = false;
        if (error.status === 401 && error.error?.code !== 'INVALID_CREDENTIALS') {
          this.auth.logout();
          void this.router.navigate(['/login'], { queryParams: { sessionExpired: 'true' } });
          return;
        }
        if (error.status === 401) {
          this.errorMessage = 'Mot de passe actuel incorrect.';
        } else if (error.status === 400) {
          this.errorMessage = 'Choisissez un nouveau mot de passe conforme et différent de l’actuel.';
        } else {
          this.errorMessage = 'Modification impossible pour le moment. Réessayez dans un instant.';
        }
      }
    });
  }
}
