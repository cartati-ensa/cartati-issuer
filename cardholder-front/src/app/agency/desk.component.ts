import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal, untracked
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { Observable, catchError, debounceTime, distinctUntilChanged, map, of, switchMap } from 'rxjs';
import { BankCardComponent } from '../cards/bank-card.component';
import { CardholderCard } from '../models/cardholder.model';
import { BankUser, ClientAccount, Handover, passwordHandover } from '../models/agency.model';
import { ReserveComponent } from '../prepaid/reserve.component';
import { AgencyService } from '../services/agency.service';
import { money, phone, shortPan, toCents } from '../shared/money';
import { PortraitComponent } from '../shared/portrait.component';
import { CheckSumsComponent, Sum } from './check-sums.component';
import { NewAccess, UserFormComponent } from './user-form.component';

const MIN_SEARCH = 3;
const day = new Intl.DateTimeFormat('fr-FR', {
  timeZone: 'Africa/Casablanca', day: 'numeric', month: 'long', year: 'numeric'
});

const CARD_NAMES: Record<string, string> = {
  DEBIT: 'Carte de débit', CREDIT: 'Carte de crédit', PREPAID: 'Carte prépayée'
};

/** Ce que l'agent relit avant que la banque l'enregistre. */
interface Check {
  heading: string;
  detail: string;
  sums: Sum[];
  action: string;
  run: () => void;
}

/** Le guichet : retrouver ou créer un client, puis ouvrir ses comptes et émettre ses cartes. */
@Component({
  selector: 'app-desk',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, BankCardComponent, CheckSumsComponent, PortraitComponent, ReserveComponent, UserFormComponent],
  templateUrl: './desk.component.html',
  styleUrl: './desk.component.scss'
})
export class DeskComponent {
  private readonly agency = inject(AgencyService);
  readonly query = input('');
  readonly admin = input(false);
  readonly cleared = output<void>();
  readonly handover = output<Handover>();

  readonly client = signal<BankUser | null>(null);
  readonly accounts = signal<ClientAccount[] | null>(null);
  readonly results = signal<BankUser[] | null>(null);
  /** Clients reçus depuis la connexion : le suivant dans la file revient souvent. */
  readonly seen = signal<BankUser[]>([]);
  protected readonly searchError = signal('');
  protected readonly fileError = signal('');
  /** Proposé quand la réponse s'est perdue : l'opération a peut-être eu lieu. */
  protected readonly canReload = signal(false);
  protected readonly notice = signal('');
  protected readonly saving = signal(false);
  protected readonly openingAccount = signal(false);
  protected readonly cardFor = signal('');
  /** Carte pour laquelle l'agent doit confirmer le blocage. */
  protected readonly cardToBlock = signal('');
  /** Carte prépayée dont l'agent doit confirmer avoir vu la pièce d'identité du porteur. */
  protected readonly cardToVerify = signal('');
  protected readonly askReset = signal(false);
  protected readonly check = signal<Check | null>(null);

  protected readonly tooShort = computed(() => {
    const length = this.query().trim().length;
    return length > 0 && length < MIN_SEARCH;
  });
  protected readonly money = money;
  protected readonly phone = phone;
  protected readonly shortPan = shortPan;

  constructor() {
    // Taper dans la recherche quitte le dossier ouvert
    effect(() => {
      if (this.query().trim()) {
        untracked(() => this.close());
      }
    }, { allowSignalWrites: true });

    toObservable(this.query).pipe(
      map((query) => query.trim()),
      distinctUntilChanged(),
      debounceTime(250),
      switchMap((query): Observable<BankUser[] | null> => query.length < MIN_SEARCH
        ? of(null)
        : this.agency.searchClients(query).pipe(catchError(() => {
          this.searchError.set('La recherche n’a pas abouti. Réessayez dans un instant.');
          return of(null);
        }))),
      takeUntilDestroyed()
    ).subscribe((results) => {
      this.results.set(results);
      if (results) {
        this.searchError.set('');
      }
    });
  }

  open(client: BankUser): void {
    this.cleared.emit();
    this.results.set(null);
    this.client.set(client);
    this.accounts.set(null);
    this.notice.set('');
    this.openingAccount.set(false);
    this.askReset.set(false);
    this.cardToBlock.set('');
    this.cardToVerify.set('');
    this.cardFor.set('');
    this.seen.update((list) => [client, ...list.filter((other) => other.id !== client.id)].slice(0, 6));
    this.loadAccounts();
  }

  close(): void {
    this.client.set(null);
  }

  created({ created }: NewAccess): void {
    this.open(created.user);
    this.handover.emit(passwordHandover(created));
  }

  loadAccounts(): void {
    const client = this.client();
    if (!client) {
      return;
    }
    this.fileError.set('');
    this.agency.accounts(client.id).subscribe({
      next: (accounts) => {
        // L'agent a pu passer à un autre client entre-temps
        if (this.client()?.id === client.id) {
          this.accounts.set(accounts);
          this.openingAccount.set(accounts.length === 0);
        }
      },
      error: () => {
        if (this.client()?.id === client.id) {
          this.canReload.set(true);
          this.fileError.set('Les comptes de ce client ne s’affichent pas : la banque ne répond pas.');
        }
      }
    });
  }

  openAccount(event: Event, deposit: string): void {
    event.preventDefault();
    const client = this.client();
    const cents = toCents(deposit || '0');
    if (!client || this.saving()) {
      return;
    }
    if (cents === null) {
      this.canReload.set(false);
      this.fileError.set('Le premier dépôt doit être un montant en dirhams, par exemple 1500 ou 1500,50.');
      return;
    }
    this.fileError.set('');
    this.check.set({
      heading: cents ? 'Le dépôt est-il juste ?' : 'Ouvrir ce compte sans dépôt ?',
      detail: `Nouveau compte de ${this.name(client)}`,
      sums: [{ label: 'Premier dépôt', cents }],
      action: 'Ouvrir le compte',
      run: () => this.sendAccount(client, cents)
    });
  }

  private sendAccount(client: BankUser, cents: number): void {
    this.start();
    this.agency.openAccount(client, cents).subscribe({
      next: ({ accountNumber }) => {
        this.saving.set(false);
        this.notice.set(`Compte ${accountNumber} ouvert. Il ne manque que la carte.`);
        this.openingAccount.set(false);
        this.cardFor.set(accountNumber);
        this.loadAccounts();
      },
      error: () => this.fail('Le compte n’a pas été confirmé. Rechargez le dossier avant de recommencer.')
    });
  }

  issueCard(event: Event, accountNumber: string, type: string, daily: string, monthly: string): void {
    event.preventDefault();
    const client = this.client();
    const dailyCents = toCents(daily);
    const monthlyCents = toCents(monthly);
    if (!client || this.saving()) {
      return;
    }
    if (!dailyCents || !monthlyCents || dailyCents > monthlyCents) {
      this.canReload.set(false);
      this.fileError.set('Indiquez deux plafonds en dirhams. Celui du jour ne dépasse pas celui du mois.');
      return;
    }
    this.fileError.set('');
    this.check.set({
      heading: 'Les plafonds sont-ils justes ?',
      detail: `${CARD_NAMES[type] ?? 'Carte'} pour ${this.name(client)}, compte ${accountNumber}`,
      sums: [{ label: 'Par jour', cents: dailyCents }, { label: 'Par mois', cents: monthlyCents }],
      action: 'Émettre la carte',
      run: () => this.sendCard(client, accountNumber, type, dailyCents, monthlyCents)
    });
  }

  private sendCard(client: BankUser, accountNumber: string, type: string, dailyCents: number, monthlyCents: number): void {
    this.start();
    this.agency.issueCard(accountNumber, type, dailyCents, monthlyCents).subscribe({
      next: (card) => {
        this.saving.set(false);
        this.cardFor.set('');
        this.handover.emit({ name: this.name(client), phoneNumber: client.phoneNumber, card });
        this.loadAccounts();
      },
      error: (error) => this.fail(error.status === 409
        ? 'Ce compte n’est plus actif : il ne peut pas recevoir de carte.'
        : 'La carte n’a pas été confirmée. Rechargez le dossier avant de recommencer.')
    });
  }

  protected confirm(): void {
    const check = this.check();
    this.check.set(null);
    check?.run();
  }

  blockCard(card: CardholderCard): void {
    if (this.saving()) {
      return;
    }
    this.start();
    this.agency.blockCard(card.cardToken).subscribe({
      next: () => {
        this.saving.set(false);
        this.cardToBlock.set('');
        this.notice.set(`La carte ${shortPan(card.maskedPan)} est bloquée. Tous ses paiements sont refusés.`);
        this.loadAccounts();
      },
      error: (error) => this.fail(error.status === 409
        ? 'Cette carte n’est plus active : il n’y a rien à bloquer.'
        : 'Le blocage n’a pas été confirmé : la carte paie peut-être encore. Recommencez.')
    });
  }

  verify(card: CardholderCard): void {
    const client = this.client();
    if (!client || this.saving()) {
      return;
    }
    this.start();
    this.agency.verifyPrepaid(card.cardToken, client.id).subscribe({
      next: () => {
        this.saving.set(false);
        this.cardToVerify.set('');
        this.notice.set(`Identité vérifiée : le plafond de la carte ${shortPan(card.maskedPan)} est relevé.`);
        this.loadAccounts();
      },
      error: (error) => this.fail(error.status === 409
        ? 'Cette carte ou son compte n’est plus actif : son plafond ne change pas.'
        : 'La vérification n’a pas été enregistrée. Recommencez.')
    });
  }

  unblock(): void {
    const client = this.client();
    if (!client || this.saving()) {
      return;
    }
    this.start();
    this.agency.setBlocked(client.id, false).subscribe({
      next: (updated) => {
        this.saving.set(false);
        this.client.set(updated);
        this.seen.update((list) => list.map((other) => (other.id === updated.id ? updated : other)));
        this.notice.set(`${updated.firstName} peut de nouveau se connecter.`);
      },
      error: () => this.fail('L’accès n’a pas été débloqué. Réessayez.')
    });
  }

  resetPassword(): void {
    const client = this.client();
    if (!client || this.saving()) {
      return;
    }
    this.start();
    this.agency.resetPassword(client.id).subscribe({
      next: (reset) => {
        this.saving.set(false);
        this.askReset.set(false);
        this.client.set(reset.user);
        this.handover.emit(passwordHandover(reset));
      },
      // Réponse perdue : l'ancien mot de passe est peut-être déjà remplacé, un second essai en donne un bon
      error: () => this.fail('Le nouveau mot de passe ne nous est pas parvenu. Recommencez pour en obtenir un.')
    });
  }

  private start(): void {
    this.saving.set(true);
    this.fileError.set('');
    this.notice.set('');
  }

  private fail(message: string): void {
    this.saving.set(false);
    this.canReload.set(true);
    this.fileError.set(message);
  }

  protected name(user: BankUser): string {
    return `${user.firstName} ${user.lastName}`;
  }

  protected since(user: BankUser): string {
    return day.format(new Date(user.createdAt));
  }
}
