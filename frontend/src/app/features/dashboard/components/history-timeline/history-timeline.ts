import { Component, Input, Output, EventEmitter, OnChanges, SimpleChanges, signal } from '@angular/core';
import { CurrencyPipe, DecimalPipe } from '@angular/common';
import { AnalyticsService, HistoryTimeline } from '../../../../core/services/analytics.service';

@Component({
  selector: 'app-history-timeline',
  standalone: true,
  imports: [CurrencyPipe, DecimalPipe],
  templateUrl: './history-timeline.html'
})
export class HistoryTimelineComponent implements OnChanges {
  @Input() refreshTrigger = 0;
  @Output() archived = new EventEmitter<void>();

  timeline = signal<HistoryTimeline | null>(null);
  isArchiving = signal(false);
  archiveMessage = signal('');

  constructor(private analyticsService: AnalyticsService) {}

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['refreshTrigger']) {
      this.loadTimeline();
    }
  }

  loadTimeline(): void {
    this.analyticsService.getHistoryTimeline().subscribe({
      next: (res) => this.timeline.set(res),
      error: () => {}
    });
  }

  runRetentionArchive(): void {
    if (this.isArchiving()) return;
    this.isArchiving.set(true);
    this.archiveMessage.set('');

    this.analyticsService.archiveOldTransactions(180).subscribe({
      next: (res) => {
        this.isArchiving.set(false);
        this.archiveMessage.set(
          res.archivedTransactions > 0
            ? `Summarized ${res.archivedTransactions} transactions older than 180 days into monthly totals.`
            : 'All transactions are already within the recent 180-day window.'
        );
        setTimeout(() => this.archiveMessage.set(''), 6000);
        this.loadTimeline();
        if (res.archivedTransactions > 0) {
          this.archived.emit();
        }
      },
      error: () => {
        this.isArchiving.set(false);
      }
    });
  }
}
