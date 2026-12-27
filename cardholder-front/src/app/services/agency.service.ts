import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import {
  BankUser, ClientAccount, CreatedUser, FaultMode, IssuedCard, NewUser, SettlementReport, UserFilter, UserPage
} from '../models/agency.model';

/** Espace Agence : opérations du personnel. Les droits sont vérifiés par les services, pas ici. */
@Injectable({ providedIn: 'root' })
export class AgencyService {
  private readonly http = inject(HttpClient);
  private readonly faultUrl = '/api/v1/admin/failure-mode';

  me(): Observable<BankUser> {
    return this.http.get<BankUser>('/api/users/me');
  }

  searchClients(q: string): Observable<BankUser[]> {
    return this.http.get<BankUser[]>('/api/users/clients', { params: { q } });
  }

  users(q: string, filter: UserFilter, page: number): Observable<UserPage> {
    let params = new HttpParams().set('page', page).set('size', 20);
    if (q) { params = params.set('q', q); }
    if (filter.role) { params = params.set('role', filter.role); }
    if (filter.status) { params = params.set('status', filter.status); }
    return this.http.get<UserPage>('/api/users', { params });
  }

  createUser(user: NewUser): Observable<CreatedUser> {
    return this.http.post<CreatedUser>('/api/users', user);
  }

  setBlocked(userId: string, blocked: boolean): Observable<BankUser> {
    return this.http.patch<BankUser>(`/api/users/${userId}/${blocked ? 'block' : 'unblock'}`, {});
  }

  resetPassword(userId: string): Observable<CreatedUser> {
    return this.http.post<CreatedUser>(`/api/users/${userId}/reset-password`, {});
  }

  linkMerchant(merchantId: string, userId: string): Observable<unknown> {
    return this.http.put(`/api/merchants/${encodeURIComponent(merchantId)}/users/${userId}`, {});
  }

  /** CFL-43 : panne simulée en cours, null si tout fonctionne. */
  fault(): Observable<FaultMode | null> {
    return this.http.get<{ mode: FaultMode | null }>(this.faultUrl).pipe(map((state) => state.mode ?? null));
  }

  /** Le switch répond par une phrase, pas par du JSON. */
  setFault(mode: FaultMode | null): Observable<string> {
    return mode
      ? this.http.put(this.faultUrl, null, { params: { mode }, responseType: 'text' })
      : this.http.delete(this.faultUrl, { responseType: 'text' });
  }

  /** CFL-62 : les derniers fichiers du soir comparés aux comptes de la banque, du plus récent au plus ancien. */
  settlements(): Observable<SettlementReport[]> {
    return this.http.get<{ content: SettlementReport[] }>('/api/v1/reconciliation/files', { params: { size: 60 } })
      .pipe(map((page) => page.content));
  }

  accounts(clientId: string): Observable<ClientAccount[]> {
    return this.http.get<ClientAccount[]>('/api/issuer/accounts', { params: { ownerUserId: clientId } });
  }

  openAccount(client: BankUser, initialBalanceCents: number): Observable<{ accountNumber: string }> {
    return this.http.post<{ accountNumber: string }>('/api/issuer/accounts', {
      accountHolderName: `${client.firstName} ${client.lastName}`,
      ownerUserId: client.id,
      initialBalanceCents,
      currency: 'MAD'
    });
  }

  blockCard(cardToken: string): Observable<unknown> {
    return this.http.post(`/api/issuer/cards/${encodeURIComponent(cardToken)}/block`, {});
  }

  /** L'identité du porteur est vérifiée au guichet : le plafond de sa carte prépayée augmente. */
  verifyPrepaid(cardToken: string, ownerUserId: string): Observable<unknown> {
    return this.http.put(`/api/issuer/cards/${encodeURIComponent(cardToken)}/verify`, { ownerUserId });
  }

  issueCard(accountNumber: string, cardType: string, dailyLimitCents: number, monthlyLimitCents: number) {
    return this.http.post<IssuedCard>('/api/issuer/cards', {
      accountNumber, cardType, dailyLimitCents, monthlyLimitCents
    });
  }
}
