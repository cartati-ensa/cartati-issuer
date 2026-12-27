import { HttpClient, HttpParams, HttpResponse } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable, catchError, of, throwError } from 'rxjs';
import {
  CardBlockResponse,
  CardholderAccount,
  CardholderCard,
  CardholderOperationPage,
  PendingCode
} from '../models/cardholder.model';

@Injectable({ providedIn: 'root' })
export class CardholderService {
  constructor(private readonly http: HttpClient) {}

  accounts(): Observable<CardholderAccount[]> {
    // 404 = client sans compte rattaché : une liste vide, pas une panne
    return this.http.get<CardholderAccount[]>('/api/v1/cardholder/accounts/me').pipe(
      catchError((error) => (error.status === 404 ? of([]) : throwError(() => error)))
    );
  }

  cards(): Observable<CardholderCard[]> {
    return this.http.get<CardholderCard[]>('/api/v1/cardholder/cards');
  }

  operations(page = 0, size = 20): Observable<CardholderOperationPage> {
    const params = new HttpParams()
      .set('page', page)
      .set('size', size);
    return this.http.get<CardholderOperationPage>('/api/v1/cardholder/operations', { params });
  }

  /** Réponse complète : l'en-tête Date donne l'heure du serveur, pour un compte à rebours juste. */
  pendingCodes(): Observable<HttpResponse<PendingCode[]>> {
    return this.http.get<PendingCode[]>('/api/v1/cardholder/authorizations/pending-otp', { observe: 'response' });
  }

  /** transactionId identifie la recharge : la renvoyer ne débite pas deux fois. */
  topUp(cardToken: string, transactionId: string, amountCents: number): Observable<unknown> {
    return this.http.post(`/api/v1/cardholder/cards/${encodeURIComponent(cardToken)}/top-up`, { transactionId, amountCents });
  }

  closeCard(cardToken: string): Observable<unknown> {
    return this.http.post(`/api/v1/cardholder/cards/${encodeURIComponent(cardToken)}/close`, {});
  }

  blockCard(cardToken: string): Observable<CardBlockResponse> {
    return this.http.post<CardBlockResponse>(
      `/api/issuer/cards/${encodeURIComponent(cardToken)}/block`,
      {}
    );
  }
}
