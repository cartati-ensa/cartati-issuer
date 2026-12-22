import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Role } from '../models/auth.model';
import { CreatedUser } from '../models/agency.model';
import { AgencyService } from '../services/agency.service';

export interface NewAccess {
  created: CreatedUser;
  merchantId: string | null;
}

/** Création d'une personne : un client au guichet, ou un accès du personnel ou d'un commerçant pour l'administrateur. */
@Component({
  selector: 'app-user-form',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule],
  template: `
    <form class="sheet" [formGroup]="form" (ngSubmit)="submit()">
      <h2>{{ staff() ? 'Donner un accès' : 'Nouveau client' }}</h2>
      @if (staff()) {
        <div class="field">
          <label for="role">Rôle</label>
          <select id="role" formControlName="role">
            <option value="AGENT">Agent : accueille les clients</option>
            <option value="MERCHANT">Commerçant : suit ses ventes</option>
            <option value="ADMIN">Administrateur : gère les accès</option>
          </select>
        </div>
      }
      <div class="pair">
        <div class="field">
          <label for="firstName">Prénom</label>
          <input id="firstName" formControlName="firstName" autocomplete="off" maxlength="100" />
        </div>
        <div class="field">
          <label for="lastName">Nom</label>
          <input id="lastName" formControlName="lastName" autocomplete="off" maxlength="100" />
        </div>
      </div>
      <div class="pair">
        <div class="field">
          <label for="phoneNumber">Téléphone mobile</label>
          <input id="phoneNumber" type="tel" inputmode="tel" formControlName="phoneNumber" autocomplete="off"
            placeholder="06 12 34 56 78" />
          @if (wrong('phoneNumber')) { <p class="error">Un mobile marocain : 10 chiffres, en 05, 06 ou 07.</p> }
        </div>
        <div class="field">
          <label for="nationalId">Numéro de CIN</label>
          <input id="nationalId" formControlName="nationalId" autocomplete="off" maxlength="20" />
        </div>
      </div>
      <div class="field">
        <label for="email">E-mail (facultatif)</label>
        <input id="email" type="email" formControlName="email" autocomplete="off" maxlength="150" />
        @if (wrong('email')) { <p class="error">Cette adresse n’est pas valide.</p> }
      </div>
      @if (role() === 'MERCHANT') {
        <div class="field">
          <label for="merchantId">Identifiant du commerce</label>
          <input id="merchantId" formControlName="merchantId" autocomplete="off" maxlength="64"
            aria-describedby="merchant-help" />
          <p class="help" id="merchant-help">Celui utilisé par la boutique. Souk de Mellah : M-0001.</p>
        </div>
      }
      @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
      <button type="submit" class="btn solid" [disabled]="saving()">
        {{ saving() ? 'Création…' : staff() ? 'Donner l’accès' : 'Créer le client' }}
      </button>
    </form>`
})
export class UserFormComponent {
  private readonly agency = inject(AgencyService);
  readonly staff = input(false);
  readonly created = output<NewAccess>();

  protected readonly saving = signal(false);
  protected readonly error = signal('');
  protected readonly form = inject(FormBuilder).nonNullable.group({
    role: ['AGENT' as Role],
    firstName: ['', [Validators.required, Validators.pattern(/\S/)]],
    lastName: ['', [Validators.required, Validators.pattern(/\S/)]],
    phoneNumber: ['', [Validators.required, Validators.pattern(/^\s*0\s*[5-7](\s*\d){8}\s*$/)]],
    nationalId: ['', [Validators.required, Validators.pattern(/\S/)]],
    email: ['', [Validators.email]],
    merchantId: ['M-0001', [Validators.required, Validators.pattern(/^[A-Za-z0-9-]{1,64}$/)]]
  });
  private readonly chosenRole = toSignal(this.form.controls.role.valueChanges, { initialValue: 'AGENT' as Role });
  protected readonly role = computed<Role>(() => (this.staff() ? this.chosenRole() : 'CLIENT'));

  protected wrong(name: 'phoneNumber' | 'email'): boolean {
    const control = this.form.controls[name];
    return control.touched && control.invalid && control.value !== '';
  }

  submit(): void {
    const merchantId = this.role() === 'MERCHANT' ? this.form.controls.merchantId.value : null;
    // L'identifiant du commerce ne compte que pour un commerçant
    const invalid = Object.entries(this.form.controls)
      .some(([name, control]) => control.invalid && (name !== 'merchantId' || merchantId !== null));
    if (invalid) {
      this.form.markAllAsTouched();
      this.error.set('Il manque une information, ou l’une d’elles n’est pas valide.');
      return;
    }
    if (this.saving()) {
      return;
    }
    const value = this.form.getRawValue();
    this.saving.set(true);
    this.error.set('');
    this.agency.createUser({
      role: this.role(),
      firstName: value.firstName.trim(),
      lastName: value.lastName.trim(),
      phoneNumber: value.phoneNumber.replace(/\s/g, ''),
      nationalId: value.nationalId.trim().toUpperCase(),
      email: value.email.trim() || null
    }).subscribe({
      next: (created) => {
        this.saving.set(false);
        this.form.reset({ role: value.role });
        this.created.emit({ created, merchantId });
      },
      error: (error: HttpErrorResponse) => {
        this.saving.set(false);
        this.error.set(error.status === 409 ? `${error.error?.detail ?? 'Cette personne existe déjà'}.`
          : error.status === 400 ? 'La banque refuse ces informations. Vérifiez-les.'
          : error.status === 403 ? 'Votre rôle ne permet pas de créer cet accès.'
          : 'La banque ne répond pas. Rien n’a été confirmé : cherchez la personne avant de recommencer.');
      }
    });
  }
}
