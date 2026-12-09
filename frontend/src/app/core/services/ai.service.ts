import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable, catchError, shareReplay, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';

export interface AiFinancialNarrative {
  aiPowered: boolean;
  engineLabel: string;
  ragMode?: string;
  retrievedSources?: string[];
  summaryHeadline: string;
  whatsGoingWell: string[];
  worthNoticing: string[];
  biggestPattern: string[];
  actionableAdvice: string[];
}

export interface ChatResponse {
  question: string;
  answer: string;
  ragMode?: string;
  sources?: string[];
}

@Injectable({
  providedIn: 'root'
})
export class AiService {
  private readonly aiUrl = `${environment.apiBaseUrl}/api/v1/ai`;
  private readonly storyCache = new Map<string, Observable<AiFinancialNarrative>>();

  constructor(private http: HttpClient) {}

  private buildScopeParams(
    startDate?: string,
    endDate?: string,
    statementId?: number | null,
    includeHistory = false
  ): HttpParams {
    let params = new HttpParams();
    if (statementId != null) {
      params = params.set('statementId', statementId.toString());
      if (includeHistory) {
        params = params.set('includeHistory', 'true');
      }
    } else {
      if (startDate) params = params.set('startDate', startDate);
      if (endDate) params = params.set('endDate', endDate);
    }
    return params;
  }

  private buildCacheKey(
    startDate?: string,
    endDate?: string,
    statementId?: number | null,
    includeHistory = false
  ): string {
    if (statementId != null) {
      return `stmt:${statementId}|hist:${includeHistory}`;
    }
    return `range:${startDate || ''}:${endDate || ''}`;
  }

  invalidateStoryCache(): void {
    this.storyCache.clear();
  }

  prefetchMoneyStory(
    startDate?: string,
    endDate?: string,
    statementId?: number | null,
    includeHistory = false
  ): void {
    this.getMoneyStory(startDate, endDate, statementId, includeHistory, false).subscribe({
      error: () => {
        // Ignore silent prefetch errors; component handles explicit error UI if opened
      }
    });
  }

  getMoneyStory(
    startDate?: string,
    endDate?: string,
    statementId?: number | null,
    includeHistory = false,
    forceRefresh = false
  ): Observable<AiFinancialNarrative> {
    const key = this.buildCacheKey(startDate, endDate, statementId, includeHistory);
    if (forceRefresh) {
      this.storyCache.delete(key);
    }

    const cached$ = this.storyCache.get(key);
    if (cached$) {
      return cached$;
    }

    const params = this.buildScopeParams(startDate, endDate, statementId, includeHistory);
    const request$ = this.http.get<AiFinancialNarrative>(`${this.aiUrl}/story`, { params }).pipe(
      catchError((err) => {
        this.storyCache.delete(key);
        return throwError(() => err);
      }),
      shareReplay(1)
    );

    this.storyCache.set(key, request$);
    return request$;
  }

  askAssistant(
    question: string,
    startDate?: string,
    endDate?: string,
    statementId?: number | null,
    includeHistory = false
  ): Observable<ChatResponse> {
    const params = this.buildScopeParams(startDate, endDate, statementId, includeHistory);
    return this.http.post<ChatResponse>(`${this.aiUrl}/chat`, { question }, { params });
  }
}
