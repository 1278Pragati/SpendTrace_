import { Injectable, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, tap } from 'rxjs';
import { environment } from '../../../environments/environment';

export interface LoginRequest {
  email: string;
  password: string;
}

export interface RegisterRequest {
  fullName: string;
  email: string;
  password: string;
}

export interface AuthResponse {
  token: string;
  email: string;
  id: string;
}

@Injectable({
  providedIn: 'root'
})
export class AuthService {
  private readonly apiUrl = `${environment.apiBaseUrl}/api/v1/auth`;

  currentUserSignal = signal<AuthResponse | null>(null);

  constructor(private http: HttpClient) {
    this.loadSession();
  }

  register(request: RegisterRequest): Observable<AuthResponse> {
    return this.http.post<AuthResponse>(`${this.apiUrl}/register`, request).pipe(
      tap(res => this.setSession(res))
    );
  }

  login(request: LoginRequest): Observable<AuthResponse> {
    return this.http.post<AuthResponse>(`${this.apiUrl}/login`, request).pipe(
      tap(res => this.setSession(res))
    );
  }

  logout(): void {
    localStorage.removeItem('spendtrace_session');
    this.currentUserSignal.set(null);
  }

  isLoggedIn(): boolean {
    const session = this.currentUserSignal();
    if (!session || this.isTokenExpired(session.token)) {
      if (session) this.logout();
      return false;
    }
    return true;
  }

  getToken(): string | null {
    const session = this.currentUserSignal();
    if (!session || this.isTokenExpired(session.token)) {
      if (session) this.logout();
      return null;
    }
    return session.token;
  }

  getEmail(): string | null {
    const session = this.currentUserSignal();
    return session ? session.email : null;
  }

  private setSession(response: AuthResponse): void {
    localStorage.setItem('spendtrace_session', JSON.stringify(response));
    this.currentUserSignal.set(response);
  }

  private loadSession(): void {
    const sessionStr = localStorage.getItem('spendtrace_session');
    if (sessionStr) {
      try {
        const session: AuthResponse = JSON.parse(sessionStr);
        if (session?.token && !this.isTokenExpired(session.token)) {
          this.currentUserSignal.set(session);
        } else {
          this.logout();
        }
      } catch {
        this.logout();
      }
    }
  }

  private isTokenExpired(token: string): boolean {
    try {
      const payload = JSON.parse(atob(token.split('.')[1]));
      if (!payload?.exp) return false;
      return Date.now() >= payload.exp * 1000;
    } catch {
      return true;
    }
  }
}
