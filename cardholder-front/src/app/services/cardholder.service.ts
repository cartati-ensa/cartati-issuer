import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CardBlockResponse,
  CardholderAccount,
  CardholderCard,
  CardholderOperationPage
} from '../models/cardholder.model';

@Injectable({ providedIn: 'root' })
export class CardholderService {
  constructor(private readonly http: HttpClient) {}

  accounts(): Observable<CardholderAccount[]> {
    return this.http.get<CardholderAccount[]>('/api/v1/cardholder/accounts/me');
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

  blockCard(cardToken: string): Observable<CardBlockResponse> {
    return this.http.post<CardBlockResponse>(
      `/api/issuer/cards/${encodeURIComponent(cardToken)}/block`,
      {}
    );
  }
}
