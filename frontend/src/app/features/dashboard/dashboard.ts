import { Component, OnInit, OnDestroy, signal, computed } from '@angular/core';
import { CommonModule, CurrencyPipe, DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { Subject, Subscription, forkJoin, switchMap, debounceTime } from 'rxjs';
import { AuthService } from '../../core/services/auth.service';
import { AiService } from '../../core/services/ai.service';
import {
  AnalyticsService,
  FinancialOverview,
  CategoryAnalytics,
  MerchantAnalytics,
  TimeAnalytics,
  SpendDnaProfile,
  SubscriptionInsight,
  StatementResponse
} from '../../core/services/analytics.service';
import { DashboardHeader } from './components/header/dashboard-header';
import { StatementUpload } from './components/statement-upload/statement-upload';
import { KpiCards } from './components/kpi-cards/kpi-cards';
import { CategoryAnalyticsComponent } from './components/category-analytics/category-analytics';
import { MerchantAnalyticsComponent } from './components/merchant-analytics/merchant-analytics';
import { TimeAnalysisComponent } from './components/time-analysis/time-analysis';
import { SpendDnaComponent } from './components/spend-dna/spend-dna';
import { SubscriptionsComponent } from './components/subscriptions/subscriptions';
import { TransactionsComponent } from './components/transactions/transactions';
import { AiMoneyStoryComponent } from './components/ai-money-story/ai-money-story';
import { QuickTriageComponent } from './components/quick-triage/quick-triage';
import { HistoryTimelineComponent } from './components/history-timeline/history-timeline';
import { EditorialMascot } from '../../shared/components/editorial-mascot/editorial-mascot';

export type DiaryViewMode = 'toc' | 'book' | 'ai-diary';

@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [
    CommonModule,
    CurrencyPipe,
    DatePipe,
    FormsModule,
    DashboardHeader,
    StatementUpload,
    KpiCards,
    CategoryAnalyticsComponent,
    MerchantAnalyticsComponent,
    TimeAnalysisComponent,
    SpendDnaComponent,
    SubscriptionsComponent,
    TransactionsComponent,
    AiMoneyStoryComponent,
    QuickTriageComponent,
    HistoryTimelineComponent,
    EditorialMascot
  ],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.css'
})
export class Dashboard implements OnInit, OnDestroy {
  // Diary navigation state
  viewMode = signal<DiaryViewMode>('toc');
  bookPage = signal<number>(2); // 1: Import/Shelf, 2: Behavior & Charts, 3: Merchants & Ledger, 4: AI Reflection
  fullSpreadMode = signal<boolean>(false);

  // Scope: single statement OR cumulative (either allTime or custom date range)
  activeStatement = signal<StatementResponse | null>(null);
  allTimeCumulative = signal<boolean>(true);
  startDate = signal('');
  endDate = signal('');

  // Statement shelf
  statements = signal<StatementResponse[]>([]);
  isLoadingStatements = signal(false);
  confirmDeleteId = signal<number | null>(null);
  isDeletingStatement = signal(false);
  isLoadingDemo = signal(false);

  // Data signals
  overview = signal<FinancialOverview | null>(null);
  categories = signal<CategoryAnalytics[]>([]);
  merchants = signal<MerchantAnalytics[]>([]);
  timeAnalysis = signal<TimeAnalytics | null>(null);
  profile = signal<SpendDnaProfile | null>(null);
  subscriptions = signal<SubscriptionInsight[]>([]);

  // Status flags
  isLoading = signal(false);
  hasError = signal(false);
  refreshTrigger = signal(0);
  ledgerRefreshTrigger = signal(0);
  bookNotice = signal('');

  private readonly analyticsRefreshSubject = new Subject<void>();
  private readonly subscriptionsBag = new Subscription();

  userEmail = computed(() => this.authService.getEmail() ?? '');
  userName = computed(() => this.authService.getFullName() ?? '');
  userAvatarUrl = computed(() => this.authService.getAvatarUrl() ?? '');

  activeStatementId = computed(() => this.activeStatement()?.id ?? null);

  scopeLabel = computed(() => {
    const stmt = this.activeStatement();
    if (stmt) {
      return `Single Statement · ${stmt.fileName}`;
    }
    if (this.allTimeCumulative()) {
      return 'Cumulative Ledger · All History';
    }
    return `Time Interval · ${this.startDate()} to ${this.endDate()}`;
  });

  effectiveStartDate = computed(() => {
    if (this.activeStatement() || this.allTimeCumulative()) return '';
    return this.startDate();
  });

  effectiveEndDate = computed(() => {
    if (this.activeStatement() || this.allTimeCumulative()) return '';
    return this.endDate();
  });

  constructor(
    private authService: AuthService,
    private analyticsService: AnalyticsService,
    private aiService: AiService,
    private router: Router
  ) {
    const now = new Date();
    const end = new Date(now.getFullYear(), now.getMonth(), now.getDate());
    const start = new Date(end);
    start.setDate(start.getDate() - 30);

    this.startDate.set(this.formatDate(start));
    this.endDate.set(this.formatDate(end));

    // Coalesce rapid quick-triage taps into one clean analytics & ledger refresh
    this.subscriptionsBag.add(
      this.analyticsRefreshSubject.pipe(
        debounceTime(120),
        switchMap(() => {
          const stmtId = this.activeStatementId();
          const s = this.effectiveStartDate() || undefined;
          const e = this.effectiveEndDate() || undefined;
          return forkJoin({
            overview: this.analyticsService.getOverview(s, e, stmtId),
            categories: this.analyticsService.getCategories(s, e, stmtId),
            merchants: this.analyticsService.getMerchants(s, e, 10, stmtId),
            profile: this.analyticsService.getProfile(s, e, stmtId)
          });
        })
      ).subscribe({
        next: (res) => {
          this.overview.set(res.overview);
          this.categories.set(res.categories);
          this.merchants.set(res.merchants);
          this.profile.set(res.profile);
          this.ledgerRefreshTrigger.update(v => v + 1);
          this.aiService.invalidateStoryCache();
          this.prefetchActiveStory();
        }
      })
    );
  }

  ngOnInit(): void {
    this.loadStatements();
    this.loadAllData();
  }

  ngOnDestroy(): void {
    this.subscriptionsBag.unsubscribe();
  }

  // Navigation actions
  goToContents(): void {
    this.viewMode.set('toc');
    this.loadStatements();
  }

  openNewStatementUpload(): void {
    this.fullSpreadMode.set(false);
    this.bookPage.set(1);
    this.viewMode.set('book');
  }

  openStatementAnalysis(stmt: StatementResponse, startPage = 2): void {
    this.activeStatement.set(stmt);
    this.allTimeCumulative.set(false);
    this.fullSpreadMode.set(false);
    this.bookPage.set(startPage);
    this.viewMode.set('book');
    this.loadAllData();
    this.refreshTrigger.update(v => v + 1);
  }

  openCumulativeAnalytics(useAllTime = true, startPage = 2): void {
    this.activeStatement.set(null);
    this.allTimeCumulative.set(useAllTime);
    this.fullSpreadMode.set(false);
    this.bookPage.set(startPage);
    this.viewMode.set('book');
    this.loadAllData();
    this.refreshTrigger.update(v => v + 1);
  }

  openCumulativeAiDiary(useAllTime = true): void {
    this.activeStatement.set(null);
    this.allTimeCumulative.set(useAllTime);
    this.viewMode.set('ai-diary');
    this.loadAllData();
    this.refreshTrigger.update(v => v + 1);
  }

  setBookPage(page: number): void {
    if (page < 1 || page > 4) return;
    this.fullSpreadMode.set(false);
    this.bookPage.set(page);
  }

  nextBookPage(): void {
    if (this.bookPage() < 4) {
      this.bookPage.update(p => p + 1);
    }
  }

  prevBookPage(): void {
    if (this.bookPage() > 1) {
      this.bookPage.update(p => p - 1);
    }
  }

  toggleFullSpread(): void {
    this.fullSpreadMode.update(v => !v);
  }

  onDateChange(range: { startDate: string; endDate: string }): void {
    this.activeStatement.set(null);
    this.allTimeCumulative.set(false);
    this.startDate.set(range.startDate);
    this.endDate.set(range.endDate);
    if (this.viewMode() === 'toc') {
      this.viewMode.set('book');
      this.bookPage.set(2);
    }
    this.loadAllData();
    this.refreshTrigger.update(v => v + 1);
  }

  onSelectAllTimeInterval(): void {
    this.activeStatement.set(null);
    this.allTimeCumulative.set(true);
    this.loadAllData();
    this.refreshTrigger.update(v => v + 1);
  }

  onUploadComplete(stmt: StatementResponse): void {
    this.aiService.invalidateStoryCache();
    this.loadStatements();
    if (stmt.duplicateStatement) {
      this.bookNotice.set(
        `Duplicate file recognized — opened existing "${stmt.fileName}" without adding duplicate transactions.`
      );
    } else if (stmt.skippedDuplicateCount && stmt.skippedDuplicateCount > 0) {
      this.bookNotice.set(
        `Imported ${stmt.importedCount ?? stmt.transactionCount ?? 0} new entries (skipped ${stmt.skippedDuplicateCount} overlapping duplicates; private account details removed).`
      );
    } else {
      this.bookNotice.set(
        `Imported ${stmt.importedCount ?? stmt.transactionCount ?? 0} transactions chronologically with sensitive account details removed.`
      );
    }
    setTimeout(() => this.bookNotice.set(''), 7000);
    // Immediately inspect the uploaded statement instance on Page 2 (Behavior & Visuals)
    this.openStatementAnalysis(stmt, 2);
  }

  onCategoryChanged(): void {
    this.analyticsRefreshSubject.next();
  }

  onRetentionArchived(): void {
    this.aiService.invalidateStoryCache();
    this.loadStatements();
    this.loadAllData();
    this.refreshTrigger.update(v => v + 1);
  }

  requestDeleteStatement(id: number, event: Event): void {
    event.stopPropagation();
    this.confirmDeleteId.set(id);
  }

  cancelDeleteStatement(event: Event): void {
    event.stopPropagation();
    this.confirmDeleteId.set(null);
  }

  confirmDeleteStatement(id: number, event: Event): void {
    event.stopPropagation();
    if (this.isDeletingStatement()) return;
    this.isDeletingStatement.set(true);

    this.analyticsService.deleteStatement(id).subscribe({
      next: () => {
        this.aiService.invalidateStoryCache();
        this.isDeletingStatement.set(false);
        this.confirmDeleteId.set(null);
        this.statements.update(list => list.filter(s => s.id !== id));
        if (this.activeStatementId() === id) {
          this.activeStatement.set(null);
        }
        this.loadAllData();
        this.refreshTrigger.update(v => v + 1);
      },
      error: () => {
        this.isDeletingStatement.set(false);
        this.confirmDeleteId.set(null);
      }
    });
  }

  loadDemoStatement(): void {
    if (this.isLoadingDemo()) return;
    this.isLoadingDemo.set(true);

    const dayOffset = (daysAgo: number): string => {
      const d = new Date();
      d.setDate(d.getDate() - daysAgo);
      const dd = String(d.getDate()).padStart(2, '0');
      const mm = String(d.getMonth() + 1).padStart(2, '0');
      const yyyy = d.getFullYear();
      return `${dd}-${mm}-${yyyy}`;
    };

    const csv = [
      'Date,Description,Debit,Credit',
      `${dayOffset(30)},SPOTIFY PREMIUM INDIA,119.00,`,
      `${dayOffset(29)},NETFLIX SUBSCRIPTION MONTHLY,649.00,`,
      `${dayOffset(27)},EMPLOYER SALARY MONTHLY,,75000.00`,
      `${dayOffset(24)},POS TXN SWIGGY ORDER #8821,385.00,`,
      `${dayOffset(21)},UPI/DR/62918374/RAMESH KUMAR/YESB/ramesh@okicici,65.00,`,
      `${dayOffset(18)},AMAZON PAY IN MARKETPLACE TXN,2499.00,`,
      `${dayOffset(15)},BLINKIT INSTANT GROCERIES,180.00,`,
      `${dayOffset(12)},BESCOM ELECTRICITY BILL PAYMENT,1850.00,`,
      `${dayOffset(9)},POS TXN LAXMI BHANDAR #441,540.00,`,
      `${dayOffset(7)},UBER TRIP AIRPORT RIDE,680.00,`,
      `${dayOffset(4)},UPI/DR/77129044/RAMESH KUMAR/YESB/ramesh@okicici,80.00,`,
      `${dayOffset(2)},FLIPKART ELECTRONICS PURCHASE,4299.00,`,
      `${dayOffset(0)},NETFLIX SUBSCRIPTION MONTHLY,649.00,`,
      `${dayOffset(0)},SPOTIFY PREMIUM INDIA,119.00,`
    ].join('\n');

    const demoFile = new File([csv], 'spendtrace_demo_statement.csv', { type: 'text/csv' });
    this.analyticsService.uploadStatement(demoFile).subscribe({
      next: (stmt) => {
        this.isLoadingDemo.set(false);
        this.onUploadComplete(stmt);
      },
      error: () => {
        this.isLoadingDemo.set(false);
      }
    });
  }

  logout(): void {
    this.authService.logout();
    this.router.navigate(['/login']);
  }

  loadStatements(): void {
    this.isLoadingStatements.set(true);
    this.analyticsService.getStatements().subscribe({
      next: (list) => {
        this.statements.set(list);
        this.isLoadingStatements.set(false);
      },
      error: () => {
        this.isLoadingStatements.set(false);
      }
    });
  }

  private loadAllData(): void {
    const stmtId = this.activeStatementId();
    const start = this.effectiveStartDate() || undefined;
    const end = this.effectiveEndDate() || undefined;

    this.isLoading.set(true);
    this.hasError.set(false);

    forkJoin({
      overview: this.analyticsService.getOverview(start, end, stmtId),
      categories: this.analyticsService.getCategories(start, end, stmtId),
      merchants: this.analyticsService.getMerchants(start, end, 10, stmtId),
      timeAnalysis: this.analyticsService.getTimeAnalysis(start, end, stmtId),
      profile: this.analyticsService.getProfile(start, end, stmtId),
      subscriptions: this.analyticsService.getSubscriptions(stmtId)
    }).subscribe({
      next: (res) => {
        this.overview.set(res.overview);
        this.categories.set(res.categories);
        this.merchants.set(res.merchants);
        this.timeAnalysis.set(res.timeAnalysis);
        this.profile.set(res.profile);
        this.subscriptions.set(res.subscriptions);
        this.isLoading.set(false);
        this.prefetchActiveStory();
      },
      error: () => {
        this.isLoading.set(false);
        this.hasError.set(true);
      }
    });
  }

  private loadAnalyticsOnly(): void {
    const stmtId = this.activeStatementId();
    const start = this.effectiveStartDate() || undefined;
    const end = this.effectiveEndDate() || undefined;

    forkJoin({
      overview: this.analyticsService.getOverview(start, end, stmtId),
      categories: this.analyticsService.getCategories(start, end, stmtId),
      merchants: this.analyticsService.getMerchants(start, end, 10, stmtId),
      profile: this.analyticsService.getProfile(start, end, stmtId)
    }).subscribe({
      next: (res) => {
        this.overview.set(res.overview);
        this.categories.set(res.categories);
        this.merchants.set(res.merchants);
        this.profile.set(res.profile);
      }
    });
  }

  private prefetchActiveStory(): void {
    const stmtId = this.activeStatementId();
    const start = this.effectiveStartDate() || undefined;
    const end = this.effectiveEndDate() || undefined;
    this.aiService.prefetchMoneyStory(start, end, stmtId, false);
  }

  private formatDate(date: Date): string {
    const yyyy = date.getFullYear();
    const mm = String(date.getMonth() + 1).padStart(2, '0');
    const dd = String(date.getDate()).padStart(2, '0');
    return `${yyyy}-${mm}-${dd}`;
  }
}
