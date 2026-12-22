import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { Router } from '@angular/router';
import { forkJoin } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { CardholderAccount, CardholderCard, CardholderOperationPage } from '../models/cardholder.model';
import { CardholderService } from '../services/cardholder.service';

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
        this.errorMessage = 'Impossible de charger les operations.';
      }
    });
  }

  blockCard(card: CardholderCard): void {
    if (card.status !== 'ACTIVE') {
      return;
    }
    if (!window.confirm(`Bloquer la carte ${card.maskedPan} ?`)) {
      return;
    }

    this.blockingCardToken = card.cardToken;
    this.actionMessage = '';
    this.actionError = '';
    this.cardholder.blockCard(card.cardToken).subscribe({
      next: (response) => {
        card.status = response.status;
        this.blockingCardToken = null;
        this.actionMessage = response.message;
      },
      error: (error) => {
        this.blockingCardToken = null;
        this.actionError = error.status === 409
          ? 'Cette carte ne peut pas etre bloquee dans son statut actuel.'
          : 'Le blocage de la carte a echoue.';
      }
    });
  }

  cents(value: number | null): string {
    if (value === null) {
      return 'Illimite';
    }
    return new Intl.NumberFormat('fr-MA', {
      style: 'currency',
      currency: 'MAD',
      minimumFractionDigits: 2
    }).format(value / 100);
  }

  logout(): void {
    this.auth.logout();
    void this.router.navigate(['/login']);
  }
}
