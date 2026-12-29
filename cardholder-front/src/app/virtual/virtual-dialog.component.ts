import {
  ChangeDetectionStrategy, Component, ElementRef, HostListener, OnDestroy, OnInit, afterNextRender, computed, inject, input,
  output, signal, viewChild
} from '@angular/core';
import { BankCardComponent } from '../cards/bank-card.component';
import { CardholderAccount, CardholderCard, NewVirtualCard } from '../models/cardholder.model';
import { CardholderService } from '../services/cardholder.service';
import { money, toCents } from '../shared/money';
import { inWords } from '../shared/words';

/** La boutique de démonstration : le seul commerçant que le client peut choisir par son nom. */
export const SHOP = { merchantId: 'M-0001', name: 'Souk du Mellah' };

/** CFL-55 : créer une carte virtuelle. Son numéro et son CVV ne sont montrés qu'ici, une seule fois. */
@Component({
  selector: 'app-virtual-dialog',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [BankCardComponent],
  templateUrl: './virtual-dialog.component.html',
  styleUrl: './virtual-dialog.component.scss'
})
export class VirtualDialogComponent implements OnInit, OnDestroy {
  private readonly bank = inject(CardholderService);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  /** Comptes actifs du client : au moins un. */
  readonly accounts = input.required<CardholderAccount[]>();
  /** created : la liste des cartes a changé. */
  readonly closed = output<boolean>();

  protected readonly account = signal('');
  protected readonly text = signal('');
  protected readonly shopOnly = signal(false);
  protected readonly sending = signal(false);
  protected readonly error = signal('');
  protected readonly issued = signal<NewVirtualCard | null>(null);
  protected readonly leaving = signal(false);
  protected readonly copied = signal('');
  /** Réponse perdue : la carte existe peut-être, la liste est à relire. */
  private uncertain = false;

  protected readonly shop = SHOP;
  protected readonly money = money;
  protected readonly inWords = inWords;
  protected readonly cents = computed(() => toCents(this.text()) ?? 0);

  /** La carte dessinée : un modèle vide d'abord, puis la vraie. */
  protected readonly card = computed<CardholderCard>(() => {
    const issued = this.issued();
    const soon = new Date(Date.now() + 2 * 3_600_000);
    return {
      cardToken: issued?.cardToken ?? '',
      maskedPan: issued?.maskedPan ?? '400000******0000',
      expiryMonth: issued?.expiryMonth ?? soon.getMonth() + 1,
      expiryYear: issued?.expiryYear ?? soon.getFullYear() + 4,
      status: 'ACTIVE', cardType: 'DEBIT', dailyLimitCents: null, monthlyLimitCents: null,
      virtualCard: {
        expiresAt: issued?.virtualExpiresAt ?? soon.toISOString(), maxAmountCents: this.cents(), merchantId: null
      }
    };
  });
  protected readonly until = computed(() => {
    const issued = this.issued();
    return issued && new Intl.DateTimeFormat('fr-FR', { timeZone: 'Africa/Casablanca', hour: '2-digit', minute: '2-digit' })
      .format(new Date(issued.virtualExpiresAt));
  });

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
  }

  ngOnInit(): void {
    this.account.set(this.accounts()[0].accountNumber);
  }

  ngOnDestroy(): void {
    this.dialog().nativeElement.close();
  }

  protected create(event: Event): void {
    event.preventDefault();
    if (this.sending()) {
      return;
    }
    if (!this.cents()) {
      this.error.set('Indiquez un montant en dirhams, par exemple 150 ou 150,50.');
      return;
    }
    this.sending.set(true);
    this.error.set('');
    this.bank.createVirtualCard(this.account(), this.cents(), this.shopOnly() ? SHOP.merchantId : null).subscribe({
      next: (card) => {
        this.issued.set(card);
        this.sending.set(false);
      },
      error: (error) => {
        const refused = error.status >= 400 && error.status < 500;
        this.uncertain ||= !refused;
        this.error.set(refused
          ? 'La banque a refusé de créer cette carte. Votre compte n’est peut-être plus actif.'
          : 'La banque n’a pas confirmé. Fermez : si une nouvelle carte virtuelle apparaît, bloquez-la, puis recommencez.');
        this.sending.set(false);
      }
    });
  }

  protected copy(what: string, value: string): void {
    navigator.clipboard.writeText(value).then(
      () => this.copied.set(what),
      () => this.copied.set('refus')
    );
  }

  /** Le numéro disparaît en fermant : on le rappelle avant. */
  protected leave(): void {
    if (this.issued() && !this.leaving()) {
      this.leaving.set(true);
    } else if (!this.sending()) {
      this.closed.emit(!!this.issued() || this.uncertain);
    }
  }

  protected escape(event: Event): void {
    event.preventDefault();
    if (!this.leaving()) {
      this.leave();
    }
  }

  @HostListener('window:beforeunload', ['$event'])
  protected warn(event: BeforeUnloadEvent): void {
    if (this.issued()) {
      event.preventDefault();
    }
  }
}
