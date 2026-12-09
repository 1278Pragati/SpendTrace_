import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';

export interface LargestTransaction {
  amount: number;
  merchant: string;
  date: string;
  category: string;
}

export interface FinancialOverview {
  totalIncome: number;
  totalSpending: number;
  netCashFlow: number;
  savingsRate: number;
  avgDailySpending: number;
  projectedMonthlySpend: number;
  avgTransactionValue: number;
  largestTransactionImpactPercent: number;
  totalTransactions: number;
  expenseTransactions: number;
  incomeTransactions: number;
  transferTransactions: number;
  largestTransaction: LargestTransaction | null;
}

export interface CategoryAnalytics {
  category: string;
  totalAmount: number;
  percentageShare: number;
  transactionCount: number;
  avgTransactionAmount: number;
  highestTransactionAmount: number;
  monthlyFrequency: number;
  monthOverMonthChangePercent: number;
  shareChangePercent: number;
}

export interface MerchantAnalytics {
  merchantName: string;
  totalSpent: number;
  transactionCount: number;
  avgSpent: number;
  categoryConcentrationShare: number;
}

export interface TimeAnalytics {
  weekdaySpending: number;
  weekendSpending: number;
  weekdayPercentage: number;
  weekendPercentage: number;
  dayOfWeekSpending: Record<string, number>;
  hasTimestampData: boolean;
  timeOfDaySpending: Record<string, number>;
  lateNightSpendPercentage: number;
}

export interface BehavioralInsight {
  title: string;
  metric: string;
  detail: string;
  tone: 'POSITIVE' | 'WARNING' | 'NEUTRAL';
}

export interface SpendDnaProfile {
  weekendSpendingIndex: number;
  discretionarySpendingIndex: number;
  merchantLoyaltyIndex: number;
  smallPurchaseIndex: number;
  recurringExpenseIndex: number;
  volatilityClassification: string;
  detectedBehavioralTraits: string[];
  personaArchetype: string;
  personaSummary: string;
  essentialSpend: number;
  discretionarySpend: number;
  microSpendTotal: number;
  microSpendCount: number;
  weekendAvgTransaction: number;
  weekdayAvgTransaction: number;
  peakSpendingDay: string | null;
  peakSpendingDayAmount: number;
  topThreeMerchantsShare: number;
  behavioralInsights: BehavioralInsight[];
}

export interface StatementResponse {
  id: number;
  fileName: string;
  fileType: string;
  uploadedAt: string;
  transactionCount?: number;
  totalSpending?: number;
  totalIncome?: number;
  periodStart?: string;
  periodEnd?: string;
  duplicateStatement?: boolean;
  importedCount?: number;
  skippedDuplicateCount?: number;
}

export interface SubscriptionInsight {
  merchant: string;
  averageAmount: number;
  cadence: string;
  totalOccurrences: number;
}

export interface TransactionItem {
  id: string;
  transactionDate: string;
  rawDescription: string;
  cleanMerchant: string;
  amount: number;
  type: string;
  category: string;
}

export interface PageResponse<T> {
  content: T[];
  totalPages: number;
  totalElements: number;
  number: number;
  size: number;
}

export interface MonthlyCashflow {
  month: number;
  year: number;
  totalIncome: number;
  totalExpense: number;
  netCashFlow: number;
}

export interface UnmappedMerchantGroup {
  sampleRawDescription: string;
  suggestedName: string;
  occurrenceCount: number;
  totalAmount: number;
  latestDate: string;
}

export interface MonthlySummaryItem {
  year: number;
  month: number;
  label: string;
  transactionCount: number;
  totalIncome: number;
  totalSpending: number;
  netCashFlow: number;
  savingsRate: number;
  weekendSharePercent: number;
  essentialSharePercent: number;
  microSpendTotal: number;
  personaArchetype: string;
  topCategory: string;
  categoryTotals: Record<string, number>;
  granularArchived: boolean;
}

export interface HistoryTimeline {
  hotRetentionDays: number;
  archiveCutoffDate: string;
  activeGranularTransactions: number;
  archivedMonthsCount: number;
  oldestActiveTransactionDate: string | null;
  months: MonthlySummaryItem[];
}

@Injectable({
  providedIn: 'root'
})
export class AnalyticsService {
  private readonly analyticsUrl = `${environment.apiBaseUrl}/api/v1/analytics`;
  private readonly statementsUrl = `${environment.apiBaseUrl}/api/v1/statements`;
  private readonly transactionsUrl = `${environment.apiBaseUrl}/api/v1/transactions`;

  constructor(private http: HttpClient) {}

  getStatements(): Observable<StatementResponse[]> {
    return this.http.get<StatementResponse[]>(this.statementsUrl);
  }

  deleteStatement(id: number): Observable<void> {
    return this.http.delete<void>(`${this.statementsUrl}/${id}`);
  }

  uploadStatement(file: File, password?: string): Observable<StatementResponse> {
    const formData = new FormData();
    formData.append('file', file);
    if (password && password.trim().length > 0) {
      formData.append('password', password.trim());
    }
    return this.http.post<StatementResponse>(`${this.statementsUrl}/upload`, formData);
  }

  private buildScopeParams(startDate?: string, endDate?: string, statementId?: number | null): HttpParams {
    let params = new HttpParams();
    if (statementId != null) {
      params = params.set('statementId', statementId.toString());
    } else {
      if (startDate) params = params.set('startDate', startDate);
      if (endDate) params = params.set('endDate', endDate);
    }
    return params;
  }

  getOverview(startDate?: string, endDate?: string, statementId?: number | null): Observable<FinancialOverview> {
    const params = this.buildScopeParams(startDate, endDate, statementId);
    return this.http.get<FinancialOverview>(`${this.analyticsUrl}/overview`, { params });
  }

  getCategories(startDate?: string, endDate?: string, statementId?: number | null): Observable<CategoryAnalytics[]> {
    const params = this.buildScopeParams(startDate, endDate, statementId);
    return this.http.get<CategoryAnalytics[]>(`${this.analyticsUrl}/categories`, { params });
  }

  getMerchants(startDate?: string, endDate?: string, limit = 10, statementId?: number | null): Observable<MerchantAnalytics[]> {
    const params = this.buildScopeParams(startDate, endDate, statementId).set('limit', limit.toString());
    return this.http.get<MerchantAnalytics[]>(`${this.analyticsUrl}/merchants`, { params });
  }

  getTimeAnalysis(startDate?: string, endDate?: string, statementId?: number | null): Observable<TimeAnalytics> {
    const params = this.buildScopeParams(startDate, endDate, statementId);
    return this.http.get<TimeAnalytics>(`${this.analyticsUrl}/time-analysis`, { params });
  }

  getProfile(startDate?: string, endDate?: string, statementId?: number | null): Observable<SpendDnaProfile> {
    const params = this.buildScopeParams(startDate, endDate, statementId);
    return this.http.get<SpendDnaProfile>(`${this.analyticsUrl}/profile`, { params });
  }

  getSubscriptions(statementId?: number | null): Observable<SubscriptionInsight[]> {
    let params = new HttpParams();
    if (statementId != null) {
      params = params.set('statementId', statementId.toString());
    }
    return this.http.get<SubscriptionInsight[]>(`${this.analyticsUrl}/subscriptions`, { params });
  }

  getCategoryBreakdown(): Observable<CategoryAnalytics[]> {
    return this.http.get<CategoryAnalytics[]>(`${this.analyticsUrl}/category-breakdown`);
  }

  getMonthlyCashflow(month: number, year: number): Observable<MonthlyCashflow> {
    const params = new HttpParams()
      .set('month', month.toString())
      .set('year', year.toString());
    return this.http.get<MonthlyCashflow>(`${this.analyticsUrl}/monthly-cashflow`, { params });
  }

  getTransactions(
    startDate?: string,
    endDate?: string,
    category?: string,
    search?: string,
    page: number = 0,
    size: number = 10,
    sort: string = 'transactionDate,desc',
    statementId?: number | null
  ): Observable<PageResponse<TransactionItem>> {
    let params = new HttpParams()
      .set('page', page.toString())
      .set('size', size.toString())
      .set('sort', sort);
    if (statementId != null) {
      params = params.set('statementId', statementId.toString());
    } else {
      if (startDate) params = params.set('startDate', startDate);
      if (endDate) params = params.set('endDate', endDate);
    }
    if (category) params = params.set('category', category);
    if (search) params = params.set('search', search);

    return this.http.get<PageResponse<TransactionItem>>(this.transactionsUrl, { params });
  }

  updateTransactionCategory(id: string, category: string): Observable<TransactionItem> {
    return this.http.patch<TransactionItem>(`${this.transactionsUrl}/${id}/category`, { category });
  }

  getUnmappedMerchants(startDate?: string, endDate?: string, statementId?: number | null): Observable<UnmappedMerchantGroup[]> {
    const params = this.buildScopeParams(startDate, endDate, statementId);
    return this.http.get<UnmappedMerchantGroup[]>(`${this.transactionsUrl}/unmapped`, { params });
  }

  quickTriageMerchant(
    rawDescription: string,
    cleanMerchant: string,
    category: string,
    statementId?: number | null
  ): Observable<{ updatedCount: number }> {
    return this.http.post<{ updatedCount: number }>(`${this.transactionsUrl}/quick-triage`, {
      rawDescription,
      cleanMerchant,
      category,
      statementId: statementId ?? null
    });
  }

  getHistoryTimeline(): Observable<HistoryTimeline> {
    return this.http.get<HistoryTimeline>(`${this.analyticsUrl}/history-timeline`);
  }

  archiveOldTransactions(retentionDays = 180): Observable<{ archivedTransactions: number; retentionDays: number }> {
    const params = new HttpParams().set('retentionDays', retentionDays.toString());
    return this.http.post<{ archivedTransactions: number; retentionDays: number }>(
      `${this.analyticsUrl}/retention/archive`,
      {},
      { params }
    );
  }
}
