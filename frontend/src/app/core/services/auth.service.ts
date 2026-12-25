import { Injectable, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, tap } from 'rxjs';
import { environment } from '../../../environments/environment';

export interface AuthConfig {
  googleClientId: string;
  demoModeEnabled: boolean;
}

export interface AuthResponse {
  token: string;
  email: string;
  userId: number;
  fullName?: string;
  avatarUrl?: string | null;
}

@Injectable({
  providedIn: 'root'
})
export class AuthService {
  private readonly apiUrl = `${environment.apiBaseUrl}/api/v1/auth`;
  private readonly storageKey = 'spendtrace_session';

  currentUserSignal = signal<AuthResponse | null>(null);

  constructor(private http: HttpClient) {
    this.loadSession();
  }

  getAuthConfig(): Observable<AuthConfig> {
    return this.http.get<AuthConfig>(`${this.apiUrl}/config`);
  }

  loginWithGoogle(idToken: string): Observable<AuthResponse> {
    return this.http.post<AuthResponse>(`${this.apiUrl}/google`, { idToken }).pipe(
      tap(res => this.setSession(res))
    );
  }

  loginDemo(): Observable<AuthResponse> {
    return this.http.post<AuthResponse>(`${this.apiUrl}/demo`, {}).pipe(
      tap(res => this.setSession(res))
    );
  }

  logout(): void {
    localStorage.removeItem(this.storageKey);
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

  getFullName(): string | null {
    const session = this.currentUserSignal();
    return session?.fullName ?? null;
  }

  getAvatarUrl(): string | null {
    const session = this.currentUserSignal();
    return session?.avatarUrl ?? null;
  }

  private setSession(response: AuthResponse): void {
    localStorage.setItem(this.storageKey, JSON.stringify(response));
    this.currentUserSignal.set(response);
  }

  private loadSession(): void {
    const sessionStr = localStorage.getItem(this.storageKey);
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
