import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { FaultMode } from '../models/agency.model';

export const FAULTS: { mode: FaultMode; name: string; happens: string; expected: string }[] = [
  {
    mode: 'BANQUE_LENTE',
    name: 'La banque est lente',
    happens: 'Elle réserve l’argent, mais met 8 secondes à répondre.',
    expected: 'Au bout de 5 secondes, le paiement est annulé et l’argent est libéré.'
  },
  {
    mode: 'REPONSE_PERDUE',
    name: 'La réponse se perd',
    happens: 'La banque réserve l’argent, mais sa réponse n’arrive jamais.',
    expected: 'Le paiement est annulé aussitôt et l’argent est libéré.'
  },
  {
    mode: 'BANQUE_INDISPONIBLE',
    name: 'La banque est injoignable',
    happens: 'La demande de paiement ne part pas.',
    expected: 'Le paiement reste en attente, puis il est annulé tout seul après une vingtaine de secondes. Rien n’est débité.'
  },
  {
    mode: 'MESSAGE_DUPLIQUE',
    name: 'Le message part deux fois',
    happens: 'La banque reçoit deux fois la même demande.',
    expected: 'Un seul paiement, et l’argent n’est réservé qu’une fois.'
  }
];

/** CFL-43 : l'encadrant provoque une panne, puis paie dans la boutique pour voir comment le système réagit. */
@Component({
  selector: 'app-faults',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <p class="lead">Déclenchez une panne, puis payez dans la boutique. Elle touche tous les nouveaux paiements, pour
      tout le monde, jusqu’à ce que vous l’arrêtiez.</p>
    <p class="breaker"><strong>Si la banque échoue trop souvent</strong>Après 3 échecs sur les 5 derniers paiements,
      elle n’est plus appelée : les suivants sont refusés aussitôt (banque indisponible). Une fois la panne arrêtée,
      attendez 15 secondes avant de payer.</p>
    <ul>
      @for (fault of faults; track fault.mode) {
        <li [class.on]="active() === fault.mode">
          <h2>{{ fault.name }}</h2>
          <p>{{ fault.happens }}</p>
          <p class="expected"><strong>Ce qui doit se passer</strong>{{ fault.expected }}</p>
          @if (active() === fault.mode) {
            <button type="button" class="btn danger" [disabled]="busy()" (click)="pick.emit(null)">Arrêter la panne</button>
          } @else {
            <button type="button" class="btn" [disabled]="busy()" (click)="pick.emit(fault.mode)"
              [attr.aria-label]="'Déclencher : ' + fault.name">Déclencher</button>
          }
        </li>
      }
    </ul>`,
  styles: `
    .lead { max-width: 62ch; font-size: 1.12rem; }
    .breaker { margin-top: 18px; max-width: 62ch; color: var(--ink-soft); }
    .breaker strong { display: block; color: var(--ink); }
    ul { display: grid; gap: 0 72px; margin-top: 28px; grid-template-columns: minmax(0, 1fr); }
    li { display: grid; align-content: start; justify-items: start; gap: 8px; padding: 26px 0; border-top: 2px solid var(--bank); }
    li.on { border-top: 8px solid var(--dusk); padding-top: 20px; }
    h2 { font-size: 1.55rem; line-height: 1.2; letter-spacing: -0.02em; }
    p { max-width: 48ch; }
    .expected { color: var(--ink-soft); }
    .expected strong { display: block; color: var(--ink); }
    .btn { margin-top: 8px; }
    @media (min-width: 900px) { ul { grid-template-columns: 1fr 1fr; } }`
})
export class FaultsComponent {
  readonly active = input<FaultMode | null>(null);
  readonly busy = input(false);
  readonly pick = output<FaultMode | null>();
  protected readonly faults = FAULTS;
}
