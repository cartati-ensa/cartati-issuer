import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { Router } from '@angular/router';
import { forkJoin } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { CardholderAccount, CardholderCard, CardholderOperation, CardholderOperationPage } from '../models/cardholder.model';
import { CardholderService } from '../services/cardholder.service';

const STATUS_LABELS: Record<string, string> = {
  ACTIVE: 'Active', BLOCKED: 'Bloquée', EXPIRED: 'Expirée', CANCELLED: 'Annulée',
  EN_ATTENTE: 'En attente du code', AUTORISEE: 'Autorisé', REFUSEE: 'Refusé', ANNULEE: 'Annulé',
  CAPTUREE: 'Payé', REMBOURSEE: 'Remboursé'
};

const ACCOUNT_LABELS: Record<string, string> = { ACTIVE: 'Actif', BLOCKED: 'Bloqué', CLOSED: 'Clôturé' };

const TYPE_LABELS: Record<string, string> = { DEBIT: 'Débit', CREDIT: 'Crédit', PREPAID: 'Prépayée' };

const DECLINE_LABELS: Record<string, string> = {
  SOLDE_INSUFFISANT: 'Solde insuffisant', CARTE_BLOQUEE: 'Carte bloquée', CARTE_EXPIREE: 'Carte expirée',
  PLAFOND_DEPASSE: 'Plafond dépassé', OTP_INVALIDE: 'Code invalide ou expiré',
  SUSPICION_FRAUDE: 'Paiement jugé suspect', BANQUE_INDISPONIBLE: 'Banque indisponible'
};

@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './dashboard.component.html',
  styleUrl: './dashboard.component.scss'
})
export class DashboardComponent implements OnInit {
  accounts: CardholderAccount[] = [];
  cards: CardholderCard[] = [];
  operations: CardholderOperationPage | null = null;
  loading = true;
  errorMessage = '';
  actionMessage = '';
  actionError = '';
  blockingCardToken: string | null = null;

  constructor(
    private readonly cardholder: CardholderService,
    private readonly auth: AuthService,
    private readonly router: Router
  ) {}

  ngOnInit(): void {
    this.loadAll();
  }

  loadAll(): void {
    this.loading = true;
    this.errorMessage = '';
    forkJoin({
      accounts: this.cardholder.accounts(),
      cards: this.cardholder.cards(),
      operations: this.cardholder.operations(0, 20)
    }).subscribe({
      next: ({ accounts, cards, operations }) => {
        this.accounts = accounts;
        this.cards = cards;
        this.operations = operations;
        this.loading = false;
      },
      error: () => {
        this.loading = false;
        this.errorMessage = 'Impossible de charger les informations du portefeuille.';
      }
    });
  }

  loadOperations(page: number): void {
    if (page < 0) {
      return;
    }
    this.cardholder.operations(page, 20).subscribe({
      next: (operations) => {
        this.operations = operations;
        this.errorMessage = '';
      },
      error: () => {
        this.errorMessage = 'Impossible de charger les opérations.';
      }
    });
  }

  blockCard(card: CardholderCard): void {
    if (card.status !== 'ACTIVE') {
      return;
    }
    if (!window.confirm(`Bloquer la carte ${this.pan(card.maskedPan)} ?`)) {
      return;
    }

    this.blockingCardToken = card.cardToken;
    this.actionMessage = '';
    this.actionError = '';
    this.cardholder.blockCard(card.cardToken).subscribe({
      next: (response) => {
        card.status = response.status;
        this.blockingCardToken = null;
        this.actionMessage = `La carte ${this.pan(card.maskedPan)} est bloquée.`;
      },
      error: (error) => {
        this.blockingCardToken = null;
        this.actionError = error.status === 409
          ? 'Cette carte ne peut pas être bloquée dans son statut actuel.'
          : 'Le blocage de la carte a échoué.';
      }
    });
  }

  /** Solde disponible : le solde du compte moins les paiements autorisés, pas encore débités. */
  available(account: CardholderAccount): number {
    return account.balanceCents - account.reservedBalanceCents;
  }

  pan(maskedPan: string | null): string {
    return maskedPan ? `${maskedPan.slice(0, 4)} •••• ${maskedPan.slice(-4)}` : 'Carte inconnue';
  }

  statusLabel(status: string): string {
    return STATUS_LABELS[status] ?? status;
  }

  accountLabel(status: string): string {
    return ACCOUNT_LABELS[status] ?? status;
  }

  typeLabel(type: string): string {
    return TYPE_LABELS[type] ?? type;
  }

  details(operation: CardholderOperation): string {
    if (operation.declineCode) {
      return DECLINE_LABELS[operation.declineCode] ?? operation.declineCode;
    }
    if (operation.refundedAmountCents) {
      return `${this.cents(operation.refundedAmountCents)} remboursés`;
    }
    return operation.authorizationCode ? `Autorisation ${operation.authorizationCode}` : '-';
  }

  cents(value: number | null): string {
    if (value === null) {
      return 'Illimité';
    }
    return new Intl.NumberFormat('fr-FR', {
      style: 'currency',
      currency: 'MAD',
      currencyDisplay: 'code',
      minimumFractionDigits: 2
    }).format(value / 100);
  }

  logout(): void {
    this.auth.logout();
    void this.router.navigate(['/login']);
  }
}
