import { Component, Input, Output, EventEmitter, OnChanges, SimpleChanges, signal } from '@angular/core';
import { CurrencyPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AnalyticsService, UnmappedMerchantGroup } from '../../../../core/services/analytics.service';

@Component({
  selector: 'app-quick-triage',
  standalone: true,
  imports: [CurrencyPipe, FormsModule],
  templateUrl: './quick-triage.html'
})
export class QuickTriageComponent implements OnChanges {
  @Input() startDate = '';
  @Input() endDate = '';
  @Input() statementId: number | null = null;
  @Input() refreshTrigger = 0;
  @Output() triaged = new EventEmitter<void>();

  groups = signal<UnmappedMerchantGroup[]>([]);
  showAll = signal(false);
  pendingCount = signal(0);
  statusMessage = signal('');
  errorMessage = signal('');

  readonly quickCategories = [
    'DINING', 'GROCERIES', 'SHOPPING', 'TRAVEL', 'UTILITIES', 'SUBSCRIPTION', 'TRANSFER', 'INCOME'
  ];

  private statusTimer: ReturnType<typeof setTimeout> | null = null;

  constructor(private analyticsService: AnalyticsService) {}

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['startDate'] || changes['endDate'] || changes['statementId'] || changes['refreshTrigger']) {
      this.showAll.set(false);
      this.loadUnmapped();
    }
  }

  visibleGroups(): UnmappedMerchantGroup[] {
    const all = this.groups();
    return this.showAll() ? all : all.slice(0, 4);
  }

  toggleShowAll(): void {
    this.showAll.update(v => !v);
  }

  loadUnmapped(): void {
    this.analyticsService
      .getUnmappedMerchants(this.startDate || undefined, this.endDate || undefined, this.statementId)
      .subscribe({
        next: (res) => this.groups.set(res),
        error: () => this.groups.set([])
      });
  }

  assignCategory(group: UnmappedMerchantGroup, category: string): void {
    const previousGroups = this.groups();
    const targetName = group.suggestedName;
    const rawDesc = group.sampleRawDescription;

    // Optimistically remove immediately so rapid multi-triage feels instantaneous
    this.groups.update(list =>
      list.filter(g => !(g.sampleRawDescription === rawDesc && g.suggestedName === targetName))
    );
    this.errorMessage.set('');
    this.pendingCount.update(c => c + 1);

    this.statusMessage.set(
      `Tagged "${targetName}" as ${category} (${group.occurrenceCount} row${group.occurrenceCount === 1 ? '' : 's'}) & saved rule.`
    );
    if (this.statusTimer) clearTimeout(this.statusTimer);
    this.statusTimer = setTimeout(() => this.statusMessage.set(''), 4000);

    this.analyticsService
      .quickTriageMerchant(rawDesc, targetName, category, this.statementId)
      .subscribe({
        next: (res) => {
          this.pendingCount.update(c => Math.max(0, c - 1));
          this.statusMessage.set(
            `Tagged "${targetName}" as ${category} (${res.updatedCount} row${res.updatedCount === 1 ? '' : 's'}) & saved rule.`
          );
          this.triaged.emit();
        },
        error: () => {
          this.pendingCount.update(c => Math.max(0, c - 1));
          this.groups.set(previousGroups);
          this.statusMessage.set('');
          this.errorMessage.set(`Could not save "${targetName}". Please try again.`);
        }
      });
  }
}
