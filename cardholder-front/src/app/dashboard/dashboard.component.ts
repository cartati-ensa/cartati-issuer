import {
  ChangeDetectionStrategy, Component, DestroyRef, ElementRef, OnInit, computed, inject, signal, viewChild
} from '@angular/core';
import { Router } from '@angular/router';
import { forkJoin } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { BankCardComponent } from '../cards/bank-card.component';
import { PaymentCodesComponent } from '../codes/payment-codes.component';
import { CardholderAccount, CardholderCard, CardholderOperation, VirtualCard } from '../models/cardholder.model';
import { NewsComponent } from '../news/news.component';
import { CardholderService } from '../services/cardholder.service';
import { PrepaidDialogComponent } from '../prepaid/prepaid-dialog.component';
import { ReserveComponent } from '../prepaid/reserve.component';
import { DECLINE_LABELS } from '../shared/labels';
import { LandscapeComponent, Summit } from '../shared/landscape.component';
import { money, shortPan } from '../shared/money';
import { moroccanHour, skyAt } from '../shared/sky';
import { timeLeft } from '../virtual/desert';
import { SHOP, VirtualDialogComponent } from '../virtual/virtual-dialog.component';
import { PhoneDialogComponent } from '../wallet/phone-dialog.component';

const STATUS_LABELS: Record<string, string> = {
  EN_ATTENTE: 'En attente du code', AUTORISEE: 'En cours', REFUSEE: 'Refusé', ANNULEE: 'Annulé',
  CAPTUREE: 'Payé', REMBOURSEE: 'Remboursé'
};

const SPENT = new Set(['AUTORISEE', 'CAPTUREE', 'REMBOURSEE']);
const MAX_SUMMITS = 9;
const PAGE_SIZE = 20;

const dayKey = new Intl.DateTimeFormat('fr-CA', { timeZone: 'Africa/Casablanca' });
const dayLabel = new Intl.DateTimeFormat('fr-FR', {
  timeZone: 'Africa/Casablanca', weekday: 'long', day: 'numeric', month: 'long'
});
const timeLabel = new Intl.DateTimeFormat('fr-FR', { timeZone: 'Africa/Casablanca', hour: '2-digit', minute: '2-digit' });
const shortDay = new Intl.DateTimeFormat('fr-FR', { timeZone: 'Africa/Casablanca', day: 'numeric', month: 'long' });

@Component({
  selector: 'app-dashboard',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    LandscapeComponent, BankCardComponent, PaymentCodesComponent, NewsComponent, PrepaidDialogComponent,
    ReserveComponent, VirtualDialogComponent, PhoneDialogComponent
  ],
  templateUrl: './dashboard.component.html',
  styleUrl: './dashboard.component.scss'
})
export class DashboardComponent implements OnInit {
  private readonly cardholder = inject(CardholderService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly dialog = viewChild<ElementRef<HTMLDialogElement>>('dialog');

  readonly accounts = signal<CardholderAccount[]>([]);
  readonly cards = signal<CardholderCard[]>([]);
  readonly operations = signal<CardholderOperation[]>([]);
  readonly hasMore = signal(false);
  readonly loading = signal(true);
  readonly loadingMore = signal(false);
  readonly errorMessage = signal('');
  readonly cardMessage = signal('');
  readonly cardError = signal('');
  readonly toBlock = signal<CardholderCard | null>(null);
  readonly blocking = signal(false);
  readonly prepaidAction = signal<{ card: CardholderCard; mode: 'top-up' | 'close' } | null>(null);
  readonly creatingVirtual = signal(false);
  readonly onPhone = signal<CardholderCard | null>(null);
  readonly selected = signal<number | null>(null);
  /** Avance toutes les 15 s : le soleil des cartes virtuelles descend, puis elles disparaissent. */
  protected readonly now = signal(Date.now());

  protected readonly sky = skyAt(moroccanHour(new Date()));
  protected readonly money = money;
  protected readonly shortPan = shortPan;

  protected readonly openAccounts = computed(() => this.accounts().filter((account) => account.status === 'ACTIVE'));
  /** Solde disponible : l'argent des comptes moins les paiements autorisés, pas encore débités. */
  readonly available = computed(() => this.openAccounts().reduce((sum, account) => sum + this.availableOn(account), 0));
  protected readonly reserved = computed(() =>
    this.openAccounts().reduce((sum, account) => sum + account.reservedBalanceCents, 0)
  );

  /** L'argent versé sur les cartes prépayées a quitté le compte : on le montre à côté, sinon il semble perdu. */
  protected readonly onCards = computed(() => this.cards().reduce((sum, { prepaid }) =>
    sum + (prepaid ? prepaid.balanceCents - prepaid.reservedBalanceCents : 0), 0
  ));

  protected readonly prepaidCount = computed(() => this.cards().filter(({ prepaid }) => (prepaid?.balanceCents ?? 0) > 0).length);

  /** Les cartes utilisables d'abord. Une carte virtuelle expirée ne sert plus à rien : on la retire. */
  protected readonly sortedCards = computed(() =>
    this.cards().filter(({ virtualCard }) => !virtualCard || Date.parse(virtualCard.expiresAt) > this.now()).sort((a, b) => Number(b.status === 'ACTIVE') - Number(a.status === 'ACTIVE'))
  );

  /** Les derniers paiements réussis, du plus ancien au plus récent : ils dessinent la montagne. */
  private readonly spent = computed(() =>
    this.operations().filter((operation) => SPENT.has(operation.status)).slice(0, MAX_SUMMITS).reverse()
  );
  protected readonly summits = computed<Summit[]>(() =>
    this.spent().map((operation) => ({ value: operation.amountCents, label: this.describe(operation) }))
  );
  protected readonly caption = computed(() => {
    const operation = this.spent()[this.selected() ?? -1];
    if (operation) {
      return this.describe(operation);
    }
    return this.spent().length ? 'Chaque sommet est un de vos paiements. Touchez-en un.' : '';
  });

  protected readonly days = computed(() => {
    const today = dayKey.format(new Date());
    const yesterday = dayKey.format(new Date(Date.now() - 86_400_000));
    const groups: { key: string; label: string; operations: CardholderOperation[] }[] = [];
    for (const operation of this.operations()) {
      const date = new Date(operation.respondedAt);
      const key = dayKey.format(date);
      if (groups.at(-1)?.key !== key) {
        const label = key === today ? 'Aujourd’hui' : key === yesterday ? 'Hier' : dayLabel.format(date);
        groups.push({ key, label, operations: [] });
      }
      groups.at(-1)!.operations.push(operation);
    }
    return groups;
  });

  constructor() {
    const tick = setInterval(() => this.now.set(Date.now()), 15_000);
    inject(DestroyRef).onDestroy(() => clearInterval(tick));
  }

  ngOnInit(): void {
    this.loadAll();
  }

  loadAll(): void {
    forkJoin({
      accounts: this.cardholder.accounts(),
      cards: this.cardholder.cards(),
      operations: this.cardholder.operations(0, PAGE_SIZE)
    }).subscribe({
      next: ({ accounts, cards, operations }) => {
        this.accounts.set(accounts);
        this.cards.set(cards);
        this.operations.set(operations.content);
        this.hasMore.set(!operations.last);
        this.selected.set(null);
        this.errorMessage.set('');
        this.loading.set(false);
      },
      error: () => {
        this.errorMessage.set('La banque ne répond pas. Vos informations ne sont peut-être pas à jour.');
        this.loading.set(false);
      }
    });
  }

  loadMore(): void {
    this.loadingMore.set(true);
    const page = Math.floor(this.operations().length / PAGE_SIZE);
    this.cardholder.operations(page, PAGE_SIZE).subscribe({
      next: (next) => {
        // Un paiement arrivé entre-temps décale les pages : on n'affiche jamais deux fois le même
        const known = new Set(this.operations().map((operation) => operation.transactionId));
        this.operations.update((list) => [
          ...list, ...next.content.filter((operation) => !known.has(operation.transactionId))
        ]);
        this.hasMore.set(!next.last);
        this.loadingMore.set(false);
      },
      error: () => {
        this.errorMessage.set('Impossible de charger les paiements plus anciens. Réessayez.');
        this.loadingMore.set(false);
      }
    });
  }

  askPrepaid(card: CardholderCard, mode: 'top-up' | 'close'): void {
    this.cardError.set('');
    this.cardMessage.set('');
    this.prepaidAction.set({ card, mode });
  }

  prepaidDone(message: string): void {
    this.prepaidAction.set(null);
    this.cardMessage.set(message);
    this.loadAll();
  }

  virtualClosed(created: boolean): void {
    this.creatingVirtual.set(false);
    if (created) {
      this.loadAll();
    }
  }

  phoneClosed(changed: boolean): void {
    this.onPhone.set(null);
    if (changed) {
      this.loadAll();
    }
  }

  askBlock(card: CardholderCard): void {
    this.toBlock.set(card);
    this.cardError.set('');
    this.cardMessage.set('');
    this.dialog()?.nativeElement.showModal();
  }

  closeDialog(): void {
    this.dialog()?.nativeElement.close();
  }

  confirmBlock(): void {
    const card = this.toBlock();
    if (!card || this.blocking()) {
      return;
    }
    this.blocking.set(true);
    this.cardholder.blockCard(card.cardToken).subscribe({
      next: () => {
        this.cards.update((cards) =>
          cards.map((other) => (other.cardToken === card.cardToken ? { ...other, status: 'BLOCKED' as const } : other))
        );
        this.cardMessage.set(`La carte ${shortPan(card.maskedPan)} est bloquée.`);
        this.blocking.set(false);
        this.closeDialog();
      },
      error: (error) => {
        this.cardError.set(error.status === 409
          ? 'Cette carte n’est plus active : elle ne peut pas être bloquée.'
          : 'La carte n’a pas été bloquée. Réessayez.');
        this.blocking.set(false);
        this.closeDialog();
      }
    });
  }

  protected availableOn(account: CardholderAccount): number {
    return account.balanceCents - account.reservedBalanceCents;
  }

  protected virtualLimits({ expiresAt, maxAmountCents, merchantId }: VirtualCard): string {
    const where = merchantId === null ? '' : merchantId === SHOP.merchantId
      ? `, seulement au ${SHOP.name}` : ', chez un seul commerçant';
    return `Elle vit ${timeLeft(expiresAt, this.now())} et peut payer ${money(maxAmountCents)} en tout${where}.`;
  }

  protected limit(cents: number | null): string {
    return cents === null ? 'sans plafond' : money(cents);
  }

  protected time(operation: CardholderOperation): string {
    return timeLabel.format(new Date(operation.respondedAt));
  }

  protected status(operation: CardholderOperation): string {
    const label = STATUS_LABELS[operation.status] ?? operation.status;
    if (operation.declineCode) {
      return `${label} : ${DECLINE_LABELS[operation.declineCode] ?? 'contactez votre agence'}`;
    }
    if (operation.status === 'CAPTUREE' && operation.refundedAmountCents) {
      return `${label}, ${money(operation.refundedAmountCents)} remboursés`;
    }
    return label;
  }

  private describe(operation: CardholderOperation): string {
    return `${money(operation.amountCents)} le ${shortDay.format(new Date(operation.respondedAt))}, `
      + this.status(operation).toLowerCase();
  }

  logout(): void {
    this.auth.logout();
    void this.router.navigate(['/login']);
  }
}
