import {
  ChangeDetectionStrategy, Component, DestroyRef, ElementRef, OnDestroy, OnInit, afterNextRender, computed, inject, input,
  output, signal, viewChild
} from '@angular/core';
import { Subscription } from 'rxjs';
import { BankCardComponent } from '../cards/bank-card.component';
import { CardholderCard, CardholderOperation } from '../models/cardholder.model';
import { WalletCode } from '../models/wallet.model';
import { CardholderService } from '../services/cardholder.service';
import { DECLINE_LABELS } from '../shared/labels';
import { money, shortPan } from '../shared/money';
import { PaymentQrComponent } from './payment-qr.component';

const POLL_MS = 3000;

/** CFL-55 : ajouter sa carte au téléphone, puis montrer un code au terminal du commerçant. */
@Component({
  selector: 'app-phone-dialog',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [BankCardComponent, PaymentQrComponent],
  templateUrl: './phone-dialog.component.html',
  styleUrl: './phone-dialog.component.scss'
})
export class PhoneDialogComponent implements OnInit, OnDestroy {
  private readonly bank = inject(CardholderService);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  readonly card = input.required<CardholderCard>();
  /** changed : une carte ajoutée ou un paiement fait, l'accueil est à relire. */
  readonly closed = output<boolean>();

  protected readonly adding = signal(false);
  protected readonly hidden = signal('');
  protected readonly cvv = signal('');
  protected readonly sending = signal(false);
  protected readonly error = signal('');
  protected readonly code = signal<WalletCode | null>(null);
  protected readonly payment = signal<CardholderOperation | null>(null);
  private readonly now = signal(Date.now());
  private clockOffset = 0; // heure du serveur - heure de l'appareil
  private changed = false;
  /** Paiements déjà connus à l'ouverture : un autre arrive, c'est celui du terminal. */
  private known: Set<string> | null = null;
  private poll: Subscription | null = null;

  protected readonly money = money;
  protected readonly shortPan = shortPan;
  protected readonly start = computed(() => this.card().maskedPan.slice(0, 6));
  protected readonly end = computed(() => this.card().maskedPan.slice(-4));
  protected readonly left = computed(() => {
    const code = this.code();
    return code ? Math.max(0, Math.ceil((Date.parse(code.expiresAt) - this.now()) / 1000)) : 0;
  });
  protected readonly countdown = computed(() => {
    const seconds = this.left();
    return seconds >= 60 ? `${Math.floor(seconds / 60)} min ${String(seconds % 60).padStart(2, '0')} s` : `${seconds} s`;
  });
  protected readonly refused = computed(() => this.payment()?.status === 'REFUSEE');
  protected readonly reason = computed(() => DECLINE_LABELS[this.payment()?.declineCode ?? ''] ?? 'contactez votre agence');

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
    const tick = setInterval(() => this.now.set(Date.now() + this.clockOffset), 1000);
    const poll = setInterval(() => document.hidden || this.look(), POLL_MS);
    inject(DestroyRef).onDestroy(() => {
      clearInterval(tick);
      clearInterval(poll);
      this.poll?.unsubscribe();
    });
  }

  ngOnInit(): void {
    if (this.card().inWallet) {
      this.newCode();
    } else {
      this.adding.set(true);
    }
  }

  ngOnDestroy(): void {
    this.dialog().nativeElement.close();
  }

  protected add(event: Event): void {
    event.preventDefault();
    if (this.sending()) {
      return;
    }
    if (!/^\d{6}$/.test(this.hidden()) || !/^\d{3}$/.test(this.cvv())) {
      this.error.set('Il faut les 6 chiffres cachés et les 3 chiffres du CVV.');
      return;
    }
    this.sending.set(true);
    this.error.set('');
    this.bank.addToWallet(this.card().cardToken, this.start() + this.hidden() + this.end(), this.cvv()).subscribe({
      next: () => {
        this.changed = true;
        this.sending.set(false);
        this.hidden.set('');
        this.cvv.set('');
        this.adding.set(false);
        this.newCode();
      },
      error: (error) => {
        this.cvv.set('');
        this.fail(error.status === 422
          ? 'Ces chiffres ne correspondent pas à votre carte. Relisez-la, puis recommencez.'
          : error.status === 409
            ? 'Cette carte n’est plus active : elle ne peut pas être ajoutée.'
            : 'La carte n’a pas été ajoutée : le service ne répond pas. Réessayez dans un instant.');
      }
    });
  }

  protected newCode(): void {
    if (this.sending()) {
      return;
    }
    this.sending.set(true);
    this.error.set('');
    this.code.set(null);
    this.look();
    this.bank.walletCode(this.card().cardToken).subscribe({
      next: (response) => {
        const offset = Date.parse(response.headers.get('Date') ?? '') - Date.now();
        this.clockOffset = Math.abs(offset) > 2000 ? offset : 0; // en dessous (ou absent) : simple arrondi
        this.now.set(Date.now() + this.clockOffset);
        this.code.set(response.body);
        this.sending.set(false);
      },
      error: (error) => {
        if (error.status === 409) {
          // Carte retirée côté banque, ou bloquée : l'ajout dira laquelle des deux
          this.adding.set(true);
          this.fail('Cette carte n’est plus sur votre téléphone. Ajoutez-la de nouveau.');
        } else {
          this.fail('Impossible de préparer un code : le service ne répond pas.');
        }
      }
    });
  }

  protected digits(event: Event, length: number): string {
    const field = event.target as HTMLInputElement;
    field.value = field.value.replace(/\D/g, '').slice(0, length);
    this.error.set('');
    return field.value;
  }

  protected leave(): void {
    if (!this.sending() || !this.adding()) {
      this.closed.emit(this.changed);
    }
  }

  protected escape(event: Event): void {
    event.preventDefault();
    this.leave();
  }

  /** Le terminal a-t-il fait passer le paiement ? Le client voit la réponse sans quitter l'écran. */
  private look(): void {
    if (this.adding() || this.payment() || (this.poll && !this.poll.closed)) {
      return;
    }
    this.poll = this.bank.operations(0, 5).subscribe({
      next: ({ content }) => {
        const mine = this.known && content.find((operation) =>
          !this.known!.has(operation.transactionId) && operation.maskedPan === this.card().maskedPan);
        if (mine) {
          this.changed = true;
          this.payment.set(mine);
        } else {
          this.known ??= new Set(content.map((operation) => operation.transactionId));
        }
      },
      error: () => undefined // le code reste valable : on réessaiera
    });
  }

  private fail(message: string): void {
    this.sending.set(false);
    this.error.set(message);
  }
}
