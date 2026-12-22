import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, output, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { PendingCode } from '../models/cardholder.model';
import { CardholderService } from '../services/cardholder.service';
import { money, shortPan } from '../shared/money';

const POLL_MS = 3000;
const LIFETIME_S = 300; // durée d'un code côté émetteur : sert seulement à placer le soleil

/** Codes de paiement en attente (CFL-48). Le soleil descend derrière l'Atlas : couché, le code a expiré. */
@Component({
  selector: 'app-payment-codes',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './payment-codes.component.html',
  styleUrl: './payment-codes.component.scss',
  host: { '[class.quiet]': '!codes().length && !notice() && !offline()' }
})
export class PaymentCodesComponent {
  /** Un paiement n'attend plus son code : le solde et les opérations ont changé. */
  readonly settled = output<void>();

  private readonly cardholder = inject(CardholderService);
  private readonly pending = signal<PendingCode[]>([]);
  private readonly now = signal(Date.now());
  private clockOffset = 0; // heure du serveur - heure de l'appareil
  private request: Subscription | null = null;

  protected readonly offline = signal(false);
  protected readonly notice = signal('');
  protected readonly copied = signal<string | null>(null);
  protected readonly codes = computed(() =>
    this.pending()
      .map((code) => ({ code, left: Math.ceil((Date.parse(code.otpExpiresAt) - this.now()) / 1000) }))
      .filter(({ left }) => left > 0)
      .map(({ code, left }) => {
        const ratio = Math.min(1, left / LIFETIME_S);
        const minutes = Math.floor(left / 60);
        const seconds = left % 60;
        return {
          id: code.transactionId,
          otp: code.otp,
          groups: [code.otp.slice(0, 3), code.otp.slice(3)],
          spoken: code.otp.split('').join(' '),
          amount: money(code.amountCents),
          card: shortPan(code.maskedPan),
          phase: left <= 60 ? 'dusk' : ratio <= 0.5 ? 'gold' : 'day',
          sunY: 116 - 78 * ratio,
          left: minutes ? `${minutes} min ${String(seconds).padStart(2, '0')} s` : `${seconds} s`
        };
      })
  );

  constructor() {
    const poll = setInterval(() => document.hidden || this.refresh(), POLL_MS);
    const tick = setInterval(() => this.tick(), 1000);
    const back = () => document.hidden || this.refresh(); // retour depuis la boutique
    document.addEventListener('visibilitychange', back);
    inject(DestroyRef).onDestroy(() => {
      clearInterval(poll);
      clearInterval(tick);
      document.removeEventListener('visibilitychange', back);
      this.request?.unsubscribe(); // déconnexion : une réponse en retard n'affiche plus de code
    });
    this.refresh();
  }

  refresh(): void {
    if (this.request && !this.request.closed) {
      return;
    }
    this.request = this.cardholder.pendingCodes().subscribe({
      next: (response) => {
        const offset = Date.parse(response.headers.get('Date') ?? '') - Date.now();
        this.clockOffset = Math.abs(offset) > 2000 ? offset : 0; // en dessous (ou absent) : simple arrondi
        this.offline.set(false);
        this.update(response.body ?? []);
      },
      error: () => this.offline.set(true)
    });
  }

  protected async copy(id: string, otp: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(otp);
      this.copied.set(id);
      setTimeout(() => this.copied.set(null), 2500);
    } catch {
      this.notice.set('Copie impossible : recopiez le code à la main.');
    }
  }

  private tick(): void {
    const before = this.codes();
    this.now.set(Date.now() + this.clockOffset);
    this.report(before, true);
  }

  private update(next: PendingCode[]): void {
    const before = this.codes();
    this.now.set(Date.now() + this.clockOffset);
    this.pending.set(next);
    this.report(before, false);
  }

  private report(before: { id: string; amount: string }[], expired: boolean): void {
    const ids = new Set(this.codes().map((code) => code.id));
    const gone = before.filter((code) => !ids.has(code.id));
    if (gone.length) {
      this.notice.set(expired
        ? `Le code du paiement de ${gone[0].amount} a expiré. Recommencez le paiement chez le marchand.`
        : `Le paiement de ${gone[0].amount} n’attend plus de code.`);
      this.settled.emit();
    } else if (this.codes().some((code) => !before.some((old) => old.id === code.id))) {
      this.notice.set('');
      this.settled.emit(); // un nouveau paiement réserve de l'argent : le solde disponible baisse
    }
  }
}
