import { ChangeDetectionStrategy, Component, HostListener, OnInit, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { AuthService } from '../auth/auth.service';
import { BankUser, Handover } from '../models/agency.model';
import { AgencyService } from '../services/agency.service';
import { LandscapeComponent } from '../shared/landscape.component';
import { ARCH } from '../shared/portrait.component';
import { moroccanHour, skyAt } from '../shared/sky';
import { DeskComponent } from './desk.component';
import { HandoverComponent } from './handover.component';
import { PeopleComponent } from './people.component';

/** Espace Agence : la banque vue de l'intérieur. Derrière les arcs, le même Atlas que celui des clients. */
@Component({
  selector: 'app-agency',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [LandscapeComponent, DeskComponent, PeopleComponent, HandoverComponent],
  templateUrl: './agency.component.html',
  styleUrl: './agency.component.scss'
})
export class AgencyComponent implements OnInit {
  private readonly agency = inject(AgencyService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly isAdmin = this.auth.role === 'ADMIN';
  protected readonly sky = skyAt(moroccanHour(new Date()));
  /** Le mur percé : tout le rectangle moins l'ouverture. Il déborde d'un cheveu pour ne laisser aucun joint. */
  protected readonly wall = `M-1-1H101V127H-1Z${ARCH}`;
  protected readonly opening = ARCH;

  readonly tab = signal<'clients' | 'people'>('clients');
  readonly query = signal('');
  readonly me = signal<BankUser | null>(null);
  /** Reste affiché, quoi que fasse l'agent, tant qu'il n'a pas confirmé la remise. */
  readonly handovers = signal<Handover[]>([]);

  protected readonly leaving = signal(false);

  protected readonly greeting = computed(() =>
    this.me() ? `${this.sky.greeting} ${this.me()!.firstName}` : this.sky.greeting
  );

  ngOnInit(): void {
    this.agency.me().subscribe({ next: (me) => this.me.set(me), error: () => undefined });
  }

  show(tab: 'clients' | 'people'): void {
    this.tab.set(tab);
    this.query.set('');
  }

  give(handover: Handover): void {
    this.leaving.set(false);
    this.handovers.update((list) => [handover, ...list]);
    window.scrollTo({ top: 0 });
  }

  given(handover: Handover): void {
    this.handovers.update((list) => list.filter((other) => other !== handover));
  }

  /** Fermer ou recharger la page perdrait la carte ou le mot de passe affichés : le navigateur demande confirmation. */
  @HostListener('window:beforeunload', ['$event'])
  protected keep(event: Event): void {
    if (this.handovers().length) {
      event.preventDefault();
    }
  }

  logout(): void {
    if (this.handovers().length && !this.leaving()) {
      this.leaving.set(true);
      return;
    }
    this.auth.logout();
    void this.router.navigate(['/login']);
  }
}
