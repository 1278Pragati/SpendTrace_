import { Component, Input, OnChanges, signal } from '@angular/core';
import { CurrencyPipe, DecimalPipe } from '@angular/common';
import { BaseChartDirective, provideCharts, withDefaultRegisterables } from 'ng2-charts';
import { ChartConfiguration, ChartData } from 'chart.js';
import { TimeAnalytics } from '../../../../core/services/analytics.service';
import { LoadingSkeleton } from '../../../../shared/components/loading-skeleton/loading-skeleton';
import { EmptyState } from '../../../../shared/components/empty-state/empty-state';
import { ErrorState } from '../../../../shared/components/error-state/error-state';

@Component({
  selector: 'app-time-analysis',
  standalone: true,
  imports: [CurrencyPipe, DecimalPipe, BaseChartDirective, LoadingSkeleton, EmptyState, ErrorState],
  providers: [provideCharts(withDefaultRegisterables())],
  templateUrl: './time-analysis.html'
})
export class TimeAnalysisComponent implements OnChanges {
  @Input() timeAnalysis: TimeAnalytics | null = null;
  @Input() isLoading = false;
  @Input() hasError = false;

  peakDayLabel = signal<string>('');
  peakDayAmount = signal<number>(0);

  dayChartData = signal<ChartData<'bar'>>({
    labels: [],
    datasets: [{ data: [] }]
  });

  dayChartOptions: ChartConfiguration<'bar'>['options'] = {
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
        titleFont: { size: 11, family: 'JetBrains Mono' },
        bodyFont: { size: 11, family: 'JetBrains Mono' },
        cornerRadius: 2,
        padding: 10
      }
    },
    scales: {
      y: {
        beginAtZero: true,
        grid: { color: '#e5decb' },
        border: { color: '#141514' },
        ticks: { font: { size: 10, family: 'JetBrains Mono' }, color: '#5c574e' }
      },
      x: {
        grid: { display: false },
        border: { color: '#141514' },
        ticks: { font: { size: 10, family: 'JetBrains Mono', weight: 600 }, color: '#141514' }
      }
    }
  };

  timeOfDayChartData = signal<ChartData<'bar'>>({
    labels: [],
    datasets: [{ data: [] }]
  });

  timeOfDayChartOptions: ChartConfiguration<'bar'>['options'] = {
    responsive: true,
    maintainAspectRatio: false,
    plugins: {
      legend: { display: false },
      tooltip: {
        backgroundColor: '#0d151d',
        titleColor: '#fbf8f1',
        bodyColor: '#e5decb',
        borderColor: '#2e7fb8',
        borderWidth: 1,
        cornerRadius: 2,
        padding: 10
      }
    },
    scales: {
      y: {
        beginAtZero: true,
        grid: { color: '#e5decb' },
        border: { color: '#141514' },
        ticks: { font: { size: 10, family: 'JetBrains Mono' }, color: '#5c574e' }
      },
      x: {
        grid: { display: false },
        border: { color: '#141514' },
        ticks: { font: { size: 10, family: 'JetBrains Mono' }, color: '#141514' }
      }
    }
  };

  hasData = false;

  ngOnChanges(): void {
    if (this.timeAnalysis) {
      this.hasData = (this.timeAnalysis.weekdaySpending + this.timeAnalysis.weekendSpending) > 0;
      this.updateDayChart();
      this.updateTimeOfDayChart();
    } else {
      this.hasData = false;
      this.peakDayLabel.set('');
      this.peakDayAmount.set(0);
    }
  }

  private updateDayChart(): void {
    if (!this.timeAnalysis?.dayOfWeekSpending) return;
    const days = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'];
    const labels = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
    const values = days.map(d => this.timeAnalysis!.dayOfWeekSpending[d] || 0);
    const colors = days.map((_, i) => i >= 5 ? '#e85d1a' : '#2e7fb8');

    let maxIdx = 0;
    values.forEach((v, idx) => {
      if (v > values[maxIdx]) maxIdx = idx;
    });
    this.peakDayLabel.set(values[maxIdx] > 0 ? labels[maxIdx] : '');
    this.peakDayAmount.set(values[maxIdx] || 0);

    this.dayChartData.set({
      labels,
      datasets: [{
        data: values,
        label: 'Spending',
        backgroundColor: colors,
        borderColor: '#141514',
        borderWidth: 1.5,
        borderRadius: 0
      }]
    });
  }

  private updateTimeOfDayChart(): void {
    if (!this.timeAnalysis?.hasTimestampData || !this.timeAnalysis?.timeOfDaySpending) return;
    const entries = Object.entries(this.timeAnalysis.timeOfDaySpending);
    if (entries.length === 0) return;

    this.timeOfDayChartData.set({
      labels: entries.map(([k]) => k),
      datasets: [{
        data: entries.map(([, v]) => v),
        label: 'Spending',
        backgroundColor: '#2d7a58',
        borderColor: '#141514',
        borderWidth: 1.5,
        borderRadius: 0
      }]
    });
  }
}
