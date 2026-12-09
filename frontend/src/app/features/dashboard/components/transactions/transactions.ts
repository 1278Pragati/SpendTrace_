import { Component, Input, Output, EventEmitter, OnChanges, SimpleChanges, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { CurrencyPipe, DatePipe } from '@angular/common';
import { AnalyticsService, TransactionItem, PageResponse } from '../../../../core/services/analytics.service';
import { LoadingSkeleton } from '../../../../shared/components/loading-skeleton/loading-skeleton';
import { EmptyState } from '../../../../shared/components/empty-state/empty-state';
import { ErrorState } from '../../../../shared/components/error-state/error-state';

@Component({
  selector: 'app-transactions',
  standalone: true,
  imports: [FormsModule, CurrencyPipe, DatePipe, LoadingSkeleton, EmptyState, ErrorState],
  templateUrl: './transactions.html'
})
export class TransactionsComponent implements OnChanges {
  @Input() startDate = '';
  @Input() endDate = '';
  @Input() statementId: number | null = null;
  @Input() refreshTrigger = 0;
  @Output() categoryChanged = new EventEmitter<void>();

  transactions = signal<TransactionItem[]>([]);
  isLoading = signal(false);
  hasError = signal(false);
  learnedNotice = signal('');

  currentPage = 0;
  totalPages = 0;
  totalElements = 0;
  pageSize = 10;

  searchQuery = '';
  categoryFilter = '';

  readonly availableCategories = [
    'DINING', 'GROCERIES', 'SHOPPING', 'UTILITIES', 'TRAVEL',
    'SUBSCRIPTION', 'ENTERTAINMENT', 'INCOME', 'TRANSFER', 'OTHER'
  ];

  constructor(private analyticsService: AnalyticsService) {}

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['startDate'] || changes['endDate'] || changes['statementId'] || changes['refreshTrigger']) {
      this.currentPage = 0;
      this.loadTransactions();
    }
  }

  loadTransactions(): void {
    this.isLoading.set(true);
    this.hasError.set(false);

    this.analyticsService.getTransactions(
      this.startDate,
      this.endDate,
      this.categoryFilter,
      this.searchQuery,
      this.currentPage,
      this.pageSize,
      'transactionDate,desc',
      this.statementId
    ).subscribe({
      next: (res: PageResponse<TransactionItem>) => {
        this.transactions.set(res.content);
        this.totalPages = res.totalPages;
        this.totalElements = res.totalElements;
        this.isLoading.set(false);
      },
      error: () => {
        this.isLoading.set(false);
        this.hasError.set(true);
      }
    });
  }

  onSearch(): void {
    this.currentPage = 0;
    this.loadTransactions();
  }

  onCategoryFilterChange(): void {
    this.currentPage = 0;
    this.loadTransactions();
  }

  onCategoryChange(txnId: string, event: Event): void {
    const target = event.target as HTMLSelectElement;
    const newCategory = target.value;
    if (!newCategory) return;

    const previousList = this.transactions();
    this.transactions.update(list =>
      list.map(t => (t.id === txnId ? { ...t, category: newCategory } : t))
    );

    this.analyticsService.updateTransactionCategory(txnId, newCategory).subscribe({
      next: (updated) => {
        this.learnedNotice.set(
          `Saved "${updated.cleanMerchant}" as ${newCategory} — SpendTrace will remember this for future uploads.`
        );
        setTimeout(() => this.learnedNotice.set(''), 5000);
        if (this.categoryFilter && this.categoryFilter !== newCategory) {
          this.loadTransactions();
        } else {
          this.transactions.update(list =>
            list.map(t => (t.id === txnId ? updated : t))
          );
        }
        this.categoryChanged.emit();
      },
      error: () => {
        this.transactions.set(previousList);
      }
    });
  }

  prevPage(): void {
    if (this.currentPage > 0) {
      this.currentPage--;
      this.loadTransactions();
    }
  }

  nextPage(): void {
    if (this.currentPage < this.totalPages - 1) {
      this.currentPage++;
      this.loadTransactions();
    }
  }
}
