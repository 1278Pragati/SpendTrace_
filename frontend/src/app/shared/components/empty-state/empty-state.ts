import { Component, Input, Output, EventEmitter } from '@angular/core';
import { EditorialMascot } from '../editorial-mascot/editorial-mascot';

@Component({
  selector: 'app-empty-state',
  standalone: true,
  imports: [EditorialMascot],
  template: `
    <div class="flex flex-col items-center justify-center py-9 px-4 text-center schematic-box">
      <div class="mb-3">
        <app-editorial-mascot mood="empty" [size]="60" />
      </div>
      <span class="eyebrow-tech text-[#5c574e] mb-1">NO RECORDED ENTRIES</span>
      <h4 class="font-display text-sm font-bold text-[#141514] mb-1">{{ title }}</h4>
      <p class="text-xs text-[#5c574e] max-w-xs leading-relaxed">{{ description }}</p>
      @if (actionLabel) {
        <button
          type="button"
          (click)="action.emit()"
          class="mt-4 font-mono-tech text-[11px] uppercase tracking-wider font-semibold text-[#fbf8f1] bg-[#141514] hover:bg-[#e85d1a] px-3.5 py-1.5 transition-colors cursor-pointer"
        >
          {{ actionLabel }}
        </button>
      }
    </div>
  `
})
export class EmptyState {
  @Input() title = 'No data yet';
  @Input() description = 'Upload a bank statement to start understanding your spending.';
  @Input() icon: 'upload' | 'chart' | 'search' | 'default' = 'default';
  @Input() actionLabel = '';
  @Output() action = new EventEmitter<void>();
}
