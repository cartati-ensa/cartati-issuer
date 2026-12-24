import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { Discrepancy, SettlementReport } from '../models/agency.model';
import { AgencyService } from '../services/agency.service';
import { money } from '../shared/money';

/** Une journée : le dernier fichier accepté, et le refus éventuel d'un fichier plus récent. */
export interface SettlementDay {
  key: string;
  date: string;
  report: SettlementReport | null;
  refusal: string | null;
}

export type Tile = 'ok' | 'hole' | 'cracked';

/** Au-delà, le mur ne se lit plus : tous les carreaux abîmés restent, seuls des carreaux intacts sont omis. */
const MAX_TILES = 120;

const STATUSES: Record<string, string> = { CAPTUREE: 'encaissé', REMBOURSEE: 'remboursé' };

export function byDay(reports: SettlementReport[]): SettlementDay[] {
  const days = new Map<string, SettlementReport[]>();
  for (const report of reports) {
    const key = `${report.settlementDate} ${report.issuerId}`;
    days.set(key, [...(days.get(key) ?? []), report]);
  }
  return [...days].map(([key, files]) => {
    const newest = files.reduce((a, b) => (b.sequenceNumber > a.sequenceNumber ? b : a));
    return {
      key,
      date: newest.settlementDate,
      report: files.find((file) => file.latestValid) ?? null,
      refusal: newest.validationStatus === 'FAILED_VALIDATION' ? newest.validationError ?? 'raison inconnue' : null
    };
  }).sort((a, b) => b.key.localeCompare(a.key));
}

/** Un carreau par mouvement : intact s'il concorde, absent s'il manque d'un côté, fêlé s'il diffère. */
export function tilesOf(report: SettlementReport): Tile[] {
  const damaged = report.discrepancies.map((gap): Tile => (gap.discrepancyType.startsWith('MISSING') ? 'hole' : 'cracked'));
  const total = Math.max(damaged.length, Math.min(MAX_TILES, (report.matchingCount ?? 0) + damaged.length));
  const tiles: Tile[] = Array(total).fill('ok');
  damaged.forEach((tile, index) => (tiles[Math.floor(((index + 0.5) * total) / damaged.length)] = tile));
  return tiles;
}

/** CFL-62 : ce que le switch a compté, face à ce que la banque a noté. Chaque paiement est un carreau du mur. */
@Component({
  selector: 'app-gaps',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './gaps.component.html',
  styleUrl: './gaps.component.scss'
})
export class GapsComponent implements OnInit {
  private readonly agency = inject(AgencyService);
  protected readonly money = money;

  readonly days = signal<SettlementDay[] | null>(null);
  protected readonly error = signal(false);
  private readonly picked = signal('');
  readonly day = computed(() => this.days()?.find((day) => day.key === this.picked()) ?? this.days()?.[0] ?? null);
  protected readonly tiles = computed(() => (this.day()?.report ? tilesOf(this.day()!.report!) : []));
  protected readonly omitted = computed(() => {
    const report = this.day()?.report;
    return report ? (report.matchingCount ?? 0) + report.discrepancies.length - this.tiles().length : 0;
  });

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.error.set(false);
    this.agency.settlements().subscribe({
      next: (reports) => this.days.set(byDay(reports)),
      error: () => this.error.set(true)
    });
  }

  pick(day: SettlementDay, detail: HTMLElement): void {
    this.picked.set(day.key);
    detail.focus({ preventScroll: true });
    if (detail.getBoundingClientRect().top < 0 || detail.getBoundingClientRect().top > window.innerHeight / 2) {
      detail.scrollIntoView({ block: 'start' });
    }
  }

  protected date(day: string): string {
    const text = new Date(`${day}T12:00:00Z`)
      .toLocaleDateString('fr-FR', { weekday: 'long', day: 'numeric', month: 'long', timeZone: 'UTC' });
    return text[0].toUpperCase() + text.slice(1);
  }

  protected verdict(day: SettlementDay): string {
    if (!day.report) {
      return 'Fichier refusé';
    }
    const gaps = day.report.discrepancies.length;
    if (gaps) {
      return gaps === 1 ? '1 écart' : `${gaps} écarts`;
    }
    return day.report.matchingCount ? 'Tout concorde' : 'Aucun paiement';
  }

  protected counted(count: number | null, one: string, many: string): string {
    return `${count ?? 0} ${count === 1 || !count ? one : many}`;
  }

  protected explain(gap: Discrepancy): string {
    const what = gap.movementType === 'REFUND' ? 'remboursement' : 'paiement';
    switch (gap.discrepancyType) {
      case 'MISSING_AT_ISSUER': return `Le switch a compté ce ${what}, la banque ne l’a pas.`;
      case 'MISSING_IN_FILE': return `La banque a ce ${what}, le switch ne l’a pas envoyé.`;
      case 'AMOUNT_MISMATCH': return `Les deux ont ce ${what}, mais pas au même montant.`;
      default: return `Les deux ont ce ${what}, mais pas dans le même état.`;
    }
  }

  protected side(amount: number | null, status: string | null, gap: Discrepancy): string {
    if (amount === null) {
      return 'Rien';
    }
    return gap.discrepancyType === 'STATUS_MISMATCH' && status
      ? `${money(amount)}, ${STATUSES[status] ?? status.toLowerCase()}` : money(amount);
  }
}
