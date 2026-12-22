import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, tap } from 'rxjs';
import { ChangePasswordRequest, LoginRequest, LoginResponse } from '../models/auth.model';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly loginUrl = '/api/auth/login';
  private readonly changePasswordUrl = '/api/auth/change-password';
  private readonly tokenSubject = new BehaviorSubject<string | null>(null);
  private readonly passwordChangeRequiredSubject = new BehaviorSubject<boolean>(false);

  readonly token$ = this.tokenSubject.asObservable();

  constructor(private readonly http: HttpClient) {}

  login(request: LoginRequest): Observable<LoginResponse> {
    return this.http.post<LoginResponse>(this.loginUrl, request).pipe(
      tap((response) => {
        this.tokenSubject.next(response.token);
        this.passwordChangeRequiredSubject.next(response.passwordChangeRequired);
      })
    );
  }

  changePassword(request: ChangePasswordRequest): Observable<void> {
    return this.http.post<void>(this.changePasswordUrl, request, { observe: 'body' });
  }

  get token(): string | null {
    return this.tokenSubject.value;
  }

  get passwordChangeRequired(): boolean {
    return this.passwordChangeRequiredSubject.value;
  }

  get isAuthenticated(): boolean {
    return this.token !== null && !this.isExpired(this.token);
  }

  logout(): void {
    this.tokenSubject.next(null);
    this.passwordChangeRequiredSubject.next(false);
  }

  private isExpired(token: string): boolean {
    try {
      const payload = token.split('.')[1];
      const decoded = JSON.parse(atob(payload.replace(/-/g, '+').replace(/_/g, '/')));
      return typeof decoded.exp === 'number' && decoded.exp * 1000 <= Date.now();
    } catch {
      return true;
    }
  }
}
