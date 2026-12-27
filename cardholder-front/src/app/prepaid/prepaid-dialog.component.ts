import {
  ChangeDetectionStrategy, Component, ElementRef, OnDestroy, afterNextRender, computed, inject, input, output, signal,
  viewChild
} from '@angular/core';
import { CardholderCard } from '../models/cardholder.model';
import { CardholderService } from '../services/cardholder.service';
import { money, shortPan, toCents } from '../shared/money';
import { inWords } from '../shared/words';
import { ReserveComponent } from './reserve.component';

/** CFL-73 : recharger ou clôturer une carte prépayée. Le lac montre le résultat avant que la banque l'enregistre. */
@Component({
  selector: 'app-prepaid-dialog',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReserveComponent],
  templateUrl: './prepaid-dialog.component.html',
  styleUrl: './prepaid-dialog.component.scss'
})
export class PrepaidDialogComponent implements OnDestroy {
  private readonly bank = inject(CardholderService);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  readonly card = input.required<CardholderCard>();
  readonly mode = input.required<'top-up' | 'close'>();
  /** Opération enregistrée : la phrase à afficher. */
  readonly done = output<string>();
  readonly closed = output<void>();

  protected readonly text = signal('');
  protected readonly reviewing = signal(false);
  protected readonly sending = signal(false);
  protected readonly error = signal('');
  protected readonly money = money;
  protected readonly inWords = inWords;
  protected readonly shortPan = shortPan;

  protected readonly prepaid = computed(() => this.card().prepaid!);
  protected readonly room = computed(() => Math.max(0, this.prepaid().maxBalanceCents - this.prepaid().balanceCents));
  /** Le plus petit des deux : la place sur la carte, l'argent du compte. */
  protected readonly most = computed(() => Math.max(0, Math.min(this.room(), this.prepaid().accountAvailableCents)));
  protected readonly cents = computed(() => toCents(this.text()) ?? 0);
  protected readonly choices = computed(() => [10_000, 20_000, 50_000].filter((cents) => cents < this.most()));
  protected readonly next = computed(() => {
    if (this.mode() === 'close') {
      return this.prepaid().reservedBalanceCents ? null : 0;
    }
    return this.cents() > 0 && this.cents() <= this.most() ? this.prepaid().balanceCents + this.cents() : null;
  });

  /** Une demande garde son identifiant : la renvoyer après une réponse perdue ne débite pas deux fois. */
  private request = { id: '', cents: 0 };

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
  }

  ngOnDestroy(): void {
    this.dialog().nativeElement.close();
  }

  protected choose(cents: number): void {
    this.text.set(String(cents / 100).replace('.', ','));
    this.error.set('');
  }

  protected review(event: Event): void {
    event.preventDefault();
    const cents = this.cents();
    if (!cents) {
      this.error.set('Indiquez un montant en dirhams, par exemple 150 ou 150,50.');
    } else if (cents > this.most()) {
      this.error.set(this.most() === this.room()
        ? `Cette carte ne peut plus recevoir que ${money(this.most())}.`
        : `Votre compte ne dispose que de ${money(this.most())}.`);
    } else {
      this.error.set('');
      this.reviewing.set(true);
    }
  }

  protected topUp(): void {
    const cents = this.cents();
    if (this.sending()) {
      return;
    }
    if (this.request.cents !== cents) {
      this.request = { id: crypto.randomUUID(), cents };
    }
    this.sending.set(true);
    this.error.set('');
    this.bank.topUp(this.card().cardToken, this.request.id, cents).subscribe({
      next: () => this.done.emit(`${money(cents)} versés sur la carte ${shortPan(this.card().maskedPan)}.`),
      error: (error) => this.fail(error.status === 409
        ? 'La banque a refusé : le solde ou la carte a changé entre-temps. Fermez, puis vérifiez les montants.'
        : 'La banque n’a pas confirmé. Recommencez sans crainte : cette recharge ne sera comptée qu’une fois.')
    });
  }

  protected closeCard(): void {
    if (this.sending()) {
      return;
    }
    const returned = this.prepaid().balanceCents;
    this.sending.set(true);
    this.error.set('');
    this.bank.closeCard(this.card().cardToken).subscribe({
      next: () => this.done.emit(`La carte ${shortPan(this.card().maskedPan)} est clôturée.`
        + (returned ? ` ${money(returned)} sont revenus sur votre compte.` : '')),
      error: (error) => this.fail(error.status === 409
        ? 'La banque a refusé : un paiement est en cours sur cette carte, ou votre compte n’est plus actif.'
        : 'La clôture n’a pas été confirmée. Recommencez : votre argent ne peut pas être rendu deux fois.')
    });
  }

  protected escape(event: Event): void {
    event.preventDefault();
    if (!this.sending()) {
      this.closed.emit();
    }
  }

  private fail(message: string): void {
    this.sending.set(false);
    this.error.set(message);
  }
}
