import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';
import { BankCardComponent } from '../cards/bank-card.component';
import { Handover } from '../models/agency.model';
import { phone } from '../shared/money';

/** Ce qui se remet en main propre. Ni le numéro complet, ni le CVV, ni le mot de passe ne seront réaffichés. */
@Component({
  selector: 'app-handover',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [BankCardComponent],
  template: `
    <section role="status">
      @if (handover().card; as card) {
        <app-bank-card [card]="card" [fullNumber]="card.pan" />
      }
      <div>
        <h2>À remettre à {{ handover().name }}</h2>
        <p>Notez-le maintenant : la banque ne pourra plus l’afficher.
          @if (handover().place) { À utiliser sur {{ handover().place }}. }
          @if (handover().card?.cardType === 'PREPAID') { La carte est vide : le client la recharge depuis son application. }
        </p>
        <dl>
          @if (handover().card; as card) {
            <div><dt>CVV</dt><dd>{{ card.cvv }}</dd></div>
          }
          @if (handover().password; as password) {
            <div><dt>Téléphone</dt><dd>{{ phone(handover().phoneNumber) }}</dd></div>
            <div><dt>Mot de passe provisoire</dt><dd class="secret">{{ password }}</dd></div>
          }
        </dl>
        <div class="actions">
          <button type="button" class="btn" (click)="copy()">{{ copied() || copyLabel() }}</button>
          <button type="button" class="btn solid" (click)="done.emit()">C’est remis</button>
        </div>
      </div>
    </section>`,
  styles: `
    section { display: grid; gap: 24px; padding: 24px; border-top: 6px solid var(--sun); background: var(--surface); animation: hand 0.5s cubic-bezier(0.2, 0.8, 0.2, 1); }
    app-bank-card { width: 100%; max-width: 360px; }
    h2 { font-size: 1.55rem; line-height: 1.2; letter-spacing: -0.02em; }
    p { margin-top: 6px; color: var(--ink-soft); }
    dl { display: flex; flex-wrap: wrap; gap: 14px 36px; margin-top: 16px; }
    dt { color: var(--ink-soft); font-size: 0.94rem; }
    dd { font-size: 1.45rem; font-weight: 700; font-variant-numeric: tabular-nums; }
    .secret { overflow-wrap: anywhere; user-select: all; }
    .actions { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 20px; }
    @keyframes hand { from { transform: translateY(-28px); opacity: 0; } }
    @media (min-width: 760px) { section:has(app-bank-card) { grid-template-columns: 360px minmax(0, 1fr); gap: 36px; align-items: center; } }`
})
export class HandoverComponent {
  readonly handover = input.required<Handover>();
  readonly done = output<void>();
  protected readonly copied = signal('');
  protected readonly phone = phone;

  protected copyLabel(): string {
    return this.handover().card ? 'Copier le numéro de carte' : 'Copier le mot de passe';
  }

  protected copy(): void {
    const { card, password } = this.handover();
    navigator.clipboard.writeText(card?.pan ?? password ?? '').then(
      () => this.copied.set('Copié'),
      () => this.copied.set('Copie refusée par le navigateur')
    );
  }
}
