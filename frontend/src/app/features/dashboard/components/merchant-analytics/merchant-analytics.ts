import { Component, Input } from '@angular/core';
import { CurrencyPipe, DecimalPipe } from '@angular/common';
import { MerchantAnalytics } from '../../../../core/services/analytics.service';
import { LoadingSkeleton } from '../../../../shared/components/loading-skeleton/loading-skeleton';
import { EmptyState } from '../../../../shared/components/empty-state/empty-state';
import { ErrorState } from '../../../../shared/components/error-state/error-state';

@Component({
  selector: 'app-merchant-analytics',
  standalone: true,
  imports: [CurrencyPipe, DecimalPipe, LoadingSkeleton, EmptyState, ErrorState],
  templateUrl: './merchant-analytics.html'
})
export class MerchantAnalyticsComponent {
  @Input() merchants: MerchantAnalytics[] = [];
  @Input() isLoading = false;
  @Input() hasError = false;

  getInitials(name: string): string {
    return name.substring(0, 2).toUpperCase();
  }

  getRelativeWidth(spent: number): number {
    if (this.merchants.length === 0) return 0;
    const max = Math.max(...this.merchants.map(m => m.totalSpent), 1);
    return Math.max(6, Math.min(100, (spent / max) * 100));
  }
}
