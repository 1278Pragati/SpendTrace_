import { Component, Input } from '@angular/core';
import { CurrencyPipe } from '@angular/common';
import { SubscriptionInsight } from '../../../../core/services/analytics.service';
import { LoadingSkeleton } from '../../../../shared/components/loading-skeleton/loading-skeleton';
import { EmptyState } from '../../../../shared/components/empty-state/empty-state';
import { ErrorState } from '../../../../shared/components/error-state/error-state';

@Component({
  selector: 'app-subscriptions',
  standalone: true,
  imports: [CurrencyPipe, LoadingSkeleton, EmptyState, ErrorState],
  templateUrl: './subscriptions.html'
})
export class SubscriptionsComponent {
  @Input() subscriptions: SubscriptionInsight[] = [];
  @Input() isLoading = false;
  @Input() hasError = false;

  getInitials(name: string): string {
    return name.substring(0, 2).toUpperCase();
  }
}
