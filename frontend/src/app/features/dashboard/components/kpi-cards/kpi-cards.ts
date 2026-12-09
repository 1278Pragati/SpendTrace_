import { Component, Input, OnChanges, signal } from '@angular/core';
import { CurrencyPipe, DecimalPipe } from '@angular/common';
import { FinancialOverview } from '../../../../core/services/analytics.service';
import { LoadingSkeleton } from '../../../../shared/components/loading-skeleton/loading-skeleton';

export interface CashStackBar {
  id: string;
  label: string;
  sublabel: string;
  amount: number;
  bundleCount: number;
  tone: 'income' | 'spending' | 'net-pos' | 'net-neg' | 'pace';
  formattedShort: string;
}

@Component({
  selector: 'app-kpi-cards',
  standalone: true,
  imports: [CurrencyPipe, DecimalPipe, LoadingSkeleton],
  templateUrl: './kpi-cards.html'
})
export class KpiCards implements OnChanges {
  @Input() overview: FinancialOverview | null = null;
  @Input() isLoading = false;
  @Input() hasError = false;

  stacks = signal<CashStackBar[]>([]);
  bundleUnitLabel = signal<string>('₹1,000');
  hoveredStack = signal<string | null>(null);

  ngOnChanges(): void {
    this.buildCashStacks();
  }

  private buildCashStacks(): void {
    const ov = this.overview;
    if (!ov) {
      this.stacks.set([]);
      return;
    }

    const absNet = Math.abs(ov.netCashFlow);
    const maxVal = Math.max(ov.totalIncome, ov.totalSpending, absNet, ov.projectedMonthlySpend, 1);

    // Pick a clean human-readable bundle unit so max stack sits around 7-9 bundles
    const rawUnit = maxVal / 8;
    const bundleUnit = this.niceRoundUnit(rawUnit);
    this.bundleUnitLabel.set(this.formatShortCurrency(bundleUnit));

    const toCount = (val: number): number => {
      if (val <= 0) return 1;
      return Math.max(1, Math.min(9, Math.round(val / bundleUnit)));
    };

    this.stacks.set([
      {
        id: 'income',
        label: 'Income',
        sublabel: `${ov.incomeTransactions} inflows`,
        amount: ov.totalIncome,
        bundleCount: ov.totalIncome > 0 ? toCount(ov.totalIncome) : 0,
        tone: 'income',
        formattedShort: this.formatShortCurrency(ov.totalIncome)
      },
      {
        id: 'spending',
        label: 'Spending',
        sublabel: `${ov.expenseTransactions} outflows`,
        amount: ov.totalSpending,
        bundleCount: ov.totalSpending > 0 ? toCount(ov.totalSpending) : 0,
        tone: 'spending',
        formattedShort: this.formatShortCurrency(ov.totalSpending)
      },
      {
        id: 'net',
        label: 'Net Flow',
        sublabel: ov.netCashFlow >= 0 ? 'Surplus' : 'Deficit',
        amount: ov.netCashFlow,
        bundleCount: absNet > 0 ? toCount(absNet) : 0,
        tone: ov.netCashFlow >= 0 ? 'net-pos' : 'net-neg',
        formattedShort: (ov.netCashFlow < 0 ? '-' : '') + this.formatShortCurrency(absNet)
      },
      {
        id: 'pace',
        label: '30d Pace',
        sublabel: 'Projected',
        amount: ov.projectedMonthlySpend,
        bundleCount: ov.projectedMonthlySpend > 0 ? toCount(ov.projectedMonthlySpend) : 0,
        tone: 'pace',
        formattedShort: this.formatShortCurrency(ov.projectedMonthlySpend)
      }
    ]);
  }

  private niceRoundUnit(val: number): number {
    if (val <= 100) return 100;
    const pow = Math.pow(10, Math.floor(Math.log10(val)));
    const norm = val / pow;
    if (norm <= 1.5) return pow;
    if (norm <= 3) return 2.5 * pow;
    if (norm <= 7) return 5 * pow;
    return 10 * pow;
  }

  formatShortCurrency(amount: number): string {
    const abs = Math.abs(amount);
    if (abs >= 10000000) return `₹${(abs / 10000000).toFixed(2)}Cr`;
    if (abs >= 100000) return `₹${(abs / 100000).toFixed(2)}L`;
    if (abs >= 1000) return `₹${(abs / 1000).toFixed(1)}K`;
    return `₹${Math.round(abs)}`;
  }

  getBundleIndices(count: number): number[] {
    return Array.from({ length: count }, (_, i) => i);
  }

  getSavingsGaugeDashOffset(rate: number): number {
    const clamped = Math.max(0, Math.min(100, rate));
    const circumference = 2 * Math.PI * 26;
    return circumference - (clamped / 100) * circumference;
  }
}
