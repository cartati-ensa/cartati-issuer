import {
  ChangeDetectionStrategy, Component, ElementRef, OnDestroy, afterNextRender, input, output, viewChild
} from '@angular/core';
import { money } from '../shared/money';
import { inWords } from '../shared/words';

export interface Sum {
  label: string;
  cents: number;
}

/**
 * Relire avant de valider : un montant faux mais possible (15 000 au lieu de 1 500) n'est refusé par personne d'autre.
 * Chaque somme est écrite en chiffres et en lettres.
 */
@Component({
  selector: 'app-check-sums',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog #dialog aria-labelledby="check-title" (cancel)="escape($event)">
      <div class="zellige" aria-hidden="true"></div>
      <div class="body">
        <h2 id="check-title">{{ heading() }}</h2>
        <p class="for">{{ detail() }}</p>
        <dl>
          @for (sum of sums(); track sum.label) {
            <div>
              <dt>{{ sum.label }}</dt>
              <dd><strong>{{ money(sum.cents) }}</strong><span>{{ inWords(sum.cents) }}</span></dd>
            </div>
          }
        </dl>
        <div class="choices">
          <button type="button" class="btn" autofocus (click)="closed.emit()">Corriger</button>
          <button type="button" class="btn solid" (click)="confirmed.emit()">{{ action() }}</button>
        </div>
      </div>
    </dialog>
  `,
  styles: `
    dialog { width: min(520px, calc(100vw - 32px)); padding: 0; border: 0; border-radius: 20px; color: var(--ink); overflow: hidden auto; }
    dialog::backdrop { background: rgb(8 31 36 / 72%); }
    .zellige {
      height: 36px;
      background: var(--bank) url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='36' height='36'%3E%3Cpath fill='%23e9f1ef' d='M7.5 7.5h6.1L18 3.2l4.4 4.3h6.1v6.1l4.3 4.4-4.3 4.4v6.1h-6.1L18 32.8l-4.4-4.3H7.5v-6.1L3.2 18l4.3-4.4z'/%3E%3Cpath fill='%232f8278' d='M12.5 12.5h3.2l2.3-2.3 2.3 2.3h3.2v3.2l2.3 2.3-2.3 2.3v3.2h-3.2L18 25.8l-2.3-2.3h-3.2v-3.2L10.2 18l2.3-2.3z'/%3E%3Ccircle cx='18' cy='18' r='2.6' fill='%23f4b740'/%3E%3C/svg%3E") center;
    }
    .body { padding: 24px; }
    h2 { font-size: 1.55rem; line-height: 1.2; letter-spacing: -0.02em; }
    .for { margin-top: 6px; color: var(--ink-soft); }
    dl { margin-top: 10px; }
    dl div { padding: 16px 0; border-bottom: 1px solid var(--line); }
    dt { color: var(--ink-soft); }
    dd strong { display: block; font-size: clamp(1.8rem, 8vw, 2.4rem); font-weight: 800; line-height: 1.15; letter-spacing: -0.03em; }
    dd span { font-size: 1.12rem; font-weight: 600; color: var(--bank); }
    .choices { margin-top: 22px; }
  `
})
export class CheckSumsComponent implements OnDestroy {
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');
  readonly heading = input.required<string>();
  readonly detail = input('');
  readonly sums = input.required<Sum[]>();
  readonly action = input.required<string>();
  readonly confirmed = output<void>();
  readonly closed = output<void>();
  protected readonly money = money;
  protected readonly inWords = inWords;

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
  }

  ngOnDestroy(): void {
    this.dialog().nativeElement.close(); // rend le focus au formulaire
  }

  protected escape(event: Event): void {
    event.preventDefault();
    this.closed.emit();
  }
}
