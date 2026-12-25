import { Component, Input, Output, EventEmitter } from '@angular/core';
import { FormsModule } from '@angular/forms';

@Component({
  selector: 'app-dashboard-header',
  standalone: true,
  imports: [FormsModule],
  templateUrl: './dashboard-header.html'
})
export class DashboardHeader {
  @Input() startDate = '';
  @Input() endDate = '';
  @Input() userEmail = '';
  @Input() userName = '';
  @Input() userAvatarUrl = '';
  @Input() viewMode: 'toc' | 'book' | 'ai-diary' = 'toc';
  @Input() allTimeActive = true;
  @Output() dateChange = new EventEmitter<{ startDate: string; endDate: string }>();
  @Output() allTimeClick = new EventEmitter<void>();
  @Output() navigateContents = new EventEmitter<void>();
  @Output() navigateAiDiary = new EventEmitter<void>();
  @Output() logoutClick = new EventEmitter<void>();

  localStartDate = '';
  localEndDate = '';

  ngOnChanges(): void {
    this.localStartDate = this.startDate;
    this.localEndDate = this.endDate;
  }

  applyDateRange(): void {
    if (this.localStartDate && this.localEndDate) {
      this.dateChange.emit({ startDate: this.localStartDate, endDate: this.localEndDate });
    }
  }

  applyPresetDays(days: number): void {
    const end = new Date();
    const start = new Date();
    start.setDate(end.getDate() - days);
    this.localStartDate = this.formatDate(start);
    this.localEndDate = this.formatDate(end);
    this.applyDateRange();
  }

  applyAllTime(): void {
    this.allTimeClick.emit();
  }

  logout(): void {
    this.logoutClick.emit();
  }

  private formatDate(d: Date): string {
    const yyyy = d.getFullYear();
    const mm = String(d.getMonth() + 1).padStart(2, '0');
    const dd = String(d.getDate()).padStart(2, '0');
    return `${yyyy}-${mm}-${dd}`;
  }
}
