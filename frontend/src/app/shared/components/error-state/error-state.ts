import { Component, Input, Output, EventEmitter } from '@angular/core';

@Component({
  selector: 'app-error-state',
  standalone: true,
  template: `
    <div class="flex flex-col items-center justify-center py-8 px-4 text-center border border-[#b83b2b]/40 bg-[#fdf0ed]">
      <div class="h-9 w-9 bg-[#b83b2b] text-[#fbf8f1] flex items-center justify-center mb-3 font-mono-tech text-sm font-bold">
        !
      </div>
      <span class="eyebrow-tech text-[#b83b2b] mb-1">UNABLE TO LOAD</span>
      <h4 class="font-display text-sm font-bold text-[#141514] mb-1">{{ title }}</h4>
      <p class="text-xs text-[#5c574e] max-w-xs mb-4">{{ message }}</p>
      <button
        type="button"
        (click)="retry.emit()"
        class="font-mono-tech text-[11px] uppercase tracking-wider font-semibold text-[#141514] px-3.5 py-1.5 border border-[#141514] bg-[#fbf8f1] hover:bg-[#141514] hover:text-[#fbf8f1] transition-colors cursor-pointer"
      >
        Try again
      </button>
    </div>
  `
})
export class ErrorState {
  @Input() title = 'Something went wrong';
  @Input() message = 'We couldn\'t load this data. Please try again.';
  @Output() retry = new EventEmitter<void>();
}
