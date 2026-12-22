import { CommonModule } from '@angular/common';
import { Component } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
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

  constructor(
    private readonly fb: FormBuilder,
    private readonly auth: AuthService,
    private readonly router: Router
  ) {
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
    this.auth.login(this.form.getRawValue()).subscribe({
      next: (response) => {
        this.submitting = false;
        if (response.role !== 'CLIENT') {
          this.auth.logout();
          this.errorMessage = 'Cette application est reservee aux porteurs.';
          return;
        }
        void this.router.navigate([response.passwordChangeRequired ? '/change-password' : '/']);
      },
      error: (error) => {
        this.submitting = false;
        this.errorMessage = error.status === 429
          ? 'Trop de tentatives. Reessayez dans une minute.'
          : 'Telephone ou mot de passe incorrect.';
      }
    });
  }
}
