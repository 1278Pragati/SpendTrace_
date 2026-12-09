import { Component, Input } from '@angular/core';

@Component({
  selector: 'app-loading-skeleton',
  standalone: true,
  template: `
    @switch (variant) {
      @case ('card') {
        <div class="bg-[#fbf8f1] border border-[#cbc3b2] p-4 space-y-3">
          <div class="skeleton h-2.5 w-24"></div>
          <div class="skeleton h-7 w-32"></div>
        </div>
      }
      @case ('chart') {
        <div class="bg-[#fbf8f1] border border-[#cbc3b2] p-6 space-y-4">
          <div class="skeleton h-4 w-40"></div>
          <div class="skeleton h-2 w-64"></div>
          <div class="skeleton h-48 w-full"></div>
        </div>
      }
      @case ('table-row') {
        <div class="flex items-center space-x-4 p-3 border-b border-[#e5decb]">
          <div class="skeleton h-3 w-20"></div>
          <div class="skeleton h-3 w-40 flex-1"></div>
          <div class="skeleton h-3 w-16"></div>
          <div class="skeleton h-3 w-20"></div>
          <div class="skeleton h-3 w-24"></div>
        </div>
      }
      @case ('text') {
        <div class="space-y-2">
          <div class="skeleton h-3 w-full"></div>
          <div class="skeleton h-3 w-3/4"></div>
          <div class="skeleton h-3 w-1/2"></div>
        </div>
      }
      @default {
        <div class="skeleton h-4 w-full"></div>
      }
    }
  `
})
export class LoadingSkeleton {
  @Input() variant: 'card' | 'chart' | 'table-row' | 'text' | 'default' = 'default';
}
