import { Component, Input, OnChanges, signal } from '@angular/core';
import { CurrencyPipe, DecimalPipe } from '@angular/common';
import { BaseChartDirective, provideCharts, withDefaultRegisterables } from 'ng2-charts';
import { ChartConfiguration, ChartData } from 'chart.js';
import { SpendDnaProfile } from '../../../../core/services/analytics.service';
import { LoadingSkeleton } from '../../../../shared/components/loading-skeleton/loading-skeleton';
import { EmptyState } from '../../../../shared/components/empty-state/empty-state';
import { ErrorState } from '../../../../shared/components/error-state/error-state';

interface DnaIndex {
  label: string;
  shortLabel: string;
  value: number;
  description: string;
  highlight: boolean;
}

@Component({
  selector: 'app-spend-dna',
  standalone: true,
  imports: [CurrencyPipe, DecimalPipe, BaseChartDirective, LoadingSkeleton, EmptyState, ErrorState],
  providers: [provideCharts(withDefaultRegisterables())],
  templateUrl: './spend-dna.html'
})
export class SpendDnaComponent implements OnChanges {
  @Input() profile: SpendDnaProfile | null = null;
  @Input() isLoading = false;
  @Input() hasError = false;

  indices: DnaIndex[] = [];

  radarData = signal<ChartData<'radar'>>({
    labels: [],
    datasets: [{ data: [] }]
  });

  radarOptions: ChartConfiguration<'radar'>['options'] = {
    responsive: true,
    maintainAspectRatio: false,
    plugins: {
      legend: { display: false },
      tooltip: {
        backgroundColor: '#0d151d',
        titleColor: '#fbf8f1',
        bodyColor: '#e5decb',
        borderColor: '#e85d1a',
        borderWidth: 1,
        cornerRadius: 2,
        padding: 10,
        callbacks: {
          label: (ctx) => ` ${((ctx.raw as number) * 100).toFixed(0)}%`
        }
      }
    },
    scales: {
      r: {
        angleLines: { color: '#d6cfc0' },
        grid: { color: '#d6cfc0' },
        pointLabels: {
          font: { size: 10, family: 'JetBrains Mono', weight: 600 as const },
          color: '#141514'
        },
        ticks: { display: false },
        suggestedMin: 0,
        suggestedMax: 1
      }
    }
  };

  ngOnChanges(): void {
    if (this.profile) {
      this.buildIndices();
      this.updateRadar();
    } else {
      this.indices = [];
    }
  }

  private buildIndices(): void {
    if (!this.profile) return;
    this.indices = [
      {
        label: 'Weekend Spending',
        shortLabel: 'WKND',
        value: this.profile.weekendSpendingIndex,
        description: 'Share of spending on weekends relative to weekdays',
        highlight: this.profile.weekendSpendingIndex >= 0.45
      },
      {
        label: 'Discretionary',
        shortLabel: 'DISC',
        value: this.profile.discretionarySpendingIndex,
        description: 'Proportion of spending on non-essential categories',
        highlight: this.profile.discretionarySpendingIndex >= 0.55
      },
      {
        label: 'Merchant Loyalty',
        shortLabel: 'LOYL',
        value: this.profile.merchantLoyaltyIndex,
        description: 'How concentrated spending is among few merchants',
        highlight: this.profile.merchantLoyaltyIndex >= 0.6
      },
      {
        label: 'Small Purchases',
        shortLabel: 'MICR',
        value: this.profile.smallPurchaseIndex,
        description: 'Frequency of low-value transactions',
        highlight: this.profile.smallPurchaseIndex >= 0.5
      },
      {
        label: 'Recurring Expenses',
        shortLabel: 'RECR',
        value: this.profile.recurringExpenseIndex,
        description: 'Proportion of spending that recurs regularly',
        highlight: this.profile.recurringExpenseIndex >= 0.35
      }
    ];
  }

  private updateRadar(): void {
    if (!this.profile) return;
    this.radarData.set({
      labels: ['Weekend', 'Discretionary', 'Loyalty', 'Small Txns', 'Recurring'],
      datasets: [{
        data: [
          this.profile.weekendSpendingIndex,
          this.profile.discretionarySpendingIndex,
          this.profile.merchantLoyaltyIndex,
          this.profile.smallPurchaseIndex,
          this.profile.recurringExpenseIndex
        ],
        backgroundColor: 'rgba(232, 93, 26, 0.16)',
        borderColor: '#e85d1a',
        borderWidth: 2,
        pointBackgroundColor: '#141514',
        pointBorderColor: '#fbf8f1',
        pointBorderWidth: 1.5,
        pointRadius: 4,
        pointHoverRadius: 6
      }]
    });
  }

  getDialDashOffset(value: number): number {
    const clamped = Math.max(0, Math.min(1, value));
    const circumference = 2 * Math.PI * 19;
    return circumference - clamped * circumference;
  }

  getEssentialShare(): number {
    if (!this.profile) return 50;
    const total = (this.profile.essentialSpend || 0) + (this.profile.discretionarySpend || 0);
    if (total <= 0) return 0;
    return ((this.profile.essentialSpend || 0) / total) * 100;
  }

  formatTrait(trait: string): string {
    return trait.replace(/_/g, ' ').toLowerCase().replace(/\b\w/g, c => c.toUpperCase());
  }
}
