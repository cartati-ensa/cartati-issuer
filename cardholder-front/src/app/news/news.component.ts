import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, output, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { PaymentNews } from '../models/cardholder.model';
import { CardholderService } from '../services/cardholder.service';
import { DECLINE_LABELS } from '../shared/labels';
import { money, shortPan } from '../shared/money';

const POLL_MS = 6000;
const FRESH_MS = 24 * 3600_000; // une nouvelle d'hier n'en est plus une : elle reste dans la liste des paiements
const READ_KEY = 'atlas.news.read';

const ago = (at: string, now: number): string => {
  const minutes = Math.floor(Math.max(0, now - Date.parse(at)) / 60_000);
  return minutes < 1 ? 'à l’instant' : minutes < 60 ? `il y a ${minutes} min` : `il y a ${Math.floor(minutes / 60)} h`;
};

/**
 * CFL-30 : les nouvelles des paiements, envoyées par le switch à la banque (Kafka). Une cigogne, l'oiseau des
 * remparts de Marrakech, apporte la lettre. Sans nouvelle, ou si la banque ne répond pas, rien ne s'affiche.
 */
@Component({
  selector: 'app-news',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './news.component.html',
  styleUrl: './news.component.scss',
  host: { '[class.quiet]': '!letters().length' }
})
export class NewsComponent {
  /** Une nouvelle vient d'arriver : le solde a pu changer sans action du client (remboursement, annulation). */
  readonly arrived = output<void>();

  private readonly cardholder = inject(CardholderService);
  private readonly news = signal<PaymentNews[]>([]);
  private readonly now = signal(Date.now());
  /** Identifiants, et pas une date : deux clients peuvent utiliser le même navigateur. */
  private readonly read = signal(alreadyRead());
  private known: Set<string> | null = null;
  private request: Subscription | null = null;

  protected readonly open = signal(false);
  protected readonly letters = computed(() => this.news()
    .filter(({ id, occurredAt }) => !this.read().has(id) && Date.parse(occurredAt) > this.now() - FRESH_MS)
    .map((item) => ({
      id: item.id, mood: item.type === 'REFUSEE' || item.type === 'ANNULEE' ? 'sad' : 'glad',
      text: this.describe(item), detail: `Carte ${shortPan(item.maskedPan)}, ${ago(item.occurredAt, this.now())}`
    })));
  protected readonly shown = computed(() => this.open() ? this.letters() : this.letters().slice(0, 1));

  constructor() {
    const poll = setInterval(() => document.hidden || this.refresh(), POLL_MS);
    inject(DestroyRef).onDestroy(() => {
      clearInterval(poll);
      this.request?.unsubscribe();
    });
    this.refresh();
  }

  private refresh(): void {
    if (this.request && !this.request.closed) {
      return;
    }
    this.request = this.cardholder.news().subscribe({
      next: (news) => {
        const isNew = this.known !== null && news.some(({ id }) => !this.known!.has(id));
        this.known = new Set(news.map(({ id }) => id));
        this.now.set(Date.now());
        this.news.set(news);
        if (isNew) {
          this.arrived.emit();
        }
      },
      error: () => undefined // les nouvelles sont un plus : leur absence ne gêne ni le solde ni les paiements
    });
  }

  protected markRead(): void {
    const ids = [...this.news().map(({ id }) => id), ...this.read()].slice(0, 100);
    this.read.set(new Set(ids));
    this.open.set(false);
    try {
      localStorage.setItem(READ_KEY, JSON.stringify(ids));
    } catch {
      // Stockage refusé par le navigateur : la nouvelle reviendra au prochain chargement
    }
  }

  private describe({ type, amountCents, declineCode }: PaymentNews): string {
    const amount = money(amountCents);
    switch (type) {
      case 'AUTORISEE': return `Paiement de ${amount} accepté`;
      case 'REFUSEE': return `Paiement de ${amount} refusé\u00a0: ${DECLINE_LABELS[declineCode ?? ''] ?? 'contactez votre agence'}`;
      case 'ANNULEE': return `Paiement de ${amount} annulé, l’argent est de nouveau disponible`;
      case 'REMBOURSEMENT': return `${amount} vous ont été remboursés`;
    }
  }
}

function alreadyRead(): ReadonlySet<string> {
  try {
    return new Set<string>(JSON.parse(localStorage.getItem(READ_KEY) ?? '[]'));
  } catch {
    return new Set();
  }
}
