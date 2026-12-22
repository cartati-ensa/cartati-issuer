import {
  ChangeDetectionStrategy, Component, ElementRef, computed, inject, input, output, signal, viewChild
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { catchError, debounceTime, of, switchMap } from 'rxjs';
import { Role } from '../models/auth.model';
import { BankUser, Handover, UserFilter, UserPage, passwordHandover } from '../models/agency.model';
import { AgencyService } from '../services/agency.service';
import { phone } from '../shared/money';
import { PortraitComponent } from '../shared/portrait.component';
import { NewAccess, UserFormComponent } from './user-form.component';

const ROLES: Record<Role, string> = {
  CLIENT: 'Client', AGENT: 'Agent', MERCHANT: 'Commerçant', ADMIN: 'Administrateur'
};

const FILTERS: { label: string; filter: UserFilter }[] = [
  { label: 'Tout le monde', filter: {} },
  { label: 'Bloqués', filter: { status: 'BLOCKED' } },
  { label: 'Clients', filter: { role: 'CLIENT' } },
  { label: 'Commerçants', filter: { role: 'MERCHANT' } },
  { label: 'Agents', filter: { role: 'AGENT' } },
  { label: 'Administrateurs', filter: { role: 'ADMIN' } }
];

/** Administrateur : qui a accès à la banque, qui n'en a plus. */
@Component({
  selector: 'app-people',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [PortraitComponent, UserFormComponent],
  templateUrl: './people.component.html',
  styleUrl: './people.component.scss'
})
export class PeopleComponent {
  private readonly agency = inject(AgencyService);
  private readonly dialog = viewChild<ElementRef<HTMLDialogElement>>('dialog');
  readonly query = input('');
  readonly meId = input('');
  readonly handover = output<Handover>();

  protected readonly filters = FILTERS;
  protected readonly roles = ROLES;
  protected readonly phone = phone;

  readonly filter = signal(FILTERS[0]);
  readonly users = signal<BankUser[]>([]);
  readonly total = signal<number | null>(null);
  protected readonly hasMore = signal(false);
  protected readonly error = signal('');
  protected readonly notice = signal('');
  protected readonly busy = signal('');
  /** Question posée avant d'agir sur l'accès de quelqu'un. */
  readonly asked = signal<{ user: BankUser; action: 'block' | 'reset' } | null>(null);
  /** Commerçant créé mais pas encore rattaché à son commerce : sans cela, son espace reste vide. */
  readonly unlinked = signal<{ user: BankUser; merchantId: string } | null>(null);

  private readonly wanted = computed(() => ({ q: this.query().trim(), filter: this.filter().filter }));

  constructor() {
    toObservable(this.wanted).pipe(
      debounceTime(200),
      switchMap(({ q, filter }) => this.agency.users(q, filter, 0).pipe(catchError(() => of(null)))),
      takeUntilDestroyed()
    ).subscribe((page) => this.show(page));
  }

  private show(page: UserPage | null): void {
    if (!page) {
      this.error.set('La liste ne s’affiche pas : la banque ne répond pas.');
      return;
    }
    this.error.set('');
    this.users.set(page.content);
    this.total.set(page.page.totalElements);
    this.hasMore.set(page.page.number + 1 < page.page.totalPages);
  }

  reload(): void {
    const { q, filter } = this.wanted();
    this.agency.users(q, filter, 0).subscribe({ next: (page) => this.show(page), error: () => this.show(null) });
  }

  more(): void {
    const asked = this.wanted();
    this.agency.users(asked.q, asked.filter, Math.floor(this.users().length / 20)).subscribe({
      next: (page) => {
        if (asked !== this.wanted()) {
          return;
        }
        const known = new Set(this.users().map((user) => user.id));
        this.users.update((list) => [...list, ...page.content.filter((user) => !known.has(user.id))]);
        this.hasMore.set(page.page.number + 1 < page.page.totalPages);
      },
      error: () => this.show(null)
    });
  }

  ask(user: BankUser, action: 'block' | 'reset'): void {
    this.asked.set({ user, action });
    this.dialog()?.nativeElement.showModal();
  }

  closeDialog(): void {
    this.dialog()?.nativeElement.close();
  }

  setBlocked(user: BankUser, blocked: boolean): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(user.id);
    this.error.set('');
    this.notice.set('');
    this.agency.setBlocked(user.id, blocked).subscribe({
      next: (updated) => {
        this.busy.set('');
        this.users.update((list) => list.map((other) => (other.id === updated.id ? updated : other)));
        this.notice.set(blocked
          ? `${this.name(user)} n’a plus accès à la banque.`
          : `${this.name(user)} peut de nouveau se connecter.`);
        this.closeDialog();
      },
      error: () => {
        this.busy.set('');
        this.error.set(`L’accès de ${this.name(user)} n’a pas changé. Réessayez.`);
        this.closeDialog();
      }
    });
  }

  resetPassword(user: BankUser): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(user.id);
    this.error.set('');
    this.notice.set('');
    this.agency.resetPassword(user.id).subscribe({
      next: (reset) => {
        this.busy.set('');
        this.users.update((list) => list.map((other) => (other.id === user.id ? reset.user : other)));
        this.closeDialog();
        this.handover.emit(passwordHandover(reset));
      },
      error: () => {
        this.busy.set('');
        this.error.set(`Le nouveau mot de passe de ${this.name(user)} ne nous est pas parvenu. Recommencez pour en obtenir un.`);
        this.closeDialog();
      }
    });
  }

  created({ created, merchantId }: NewAccess): void {
    const { user } = created;
    this.handover.emit(passwordHandover(created));
    this.reload();
    if (merchantId) {
      this.link(user, merchantId);
    }
  }

  link(user: BankUser, merchantId: string): void {
    this.agency.linkMerchant(merchantId, user.id).subscribe({
      next: () => {
        this.unlinked.set(null);
        this.notice.set(`${this.name(user)} suit maintenant les ventes du commerce ${merchantId}.`);
      },
      error: () => this.unlinked.set({ user, merchantId })
    });
  }

  protected name(user: BankUser): string {
    return `${user.firstName} ${user.lastName}`;
  }
}
