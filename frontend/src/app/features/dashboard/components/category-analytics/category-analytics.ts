import { Component, Input, OnChanges, signal, computed } from '@angular/core';
import { CurrencyPipe, DecimalPipe } from '@angular/common';
import { CategoryAnalytics as CategoryData } from '../../../../core/services/analytics.service';
import { LoadingSkeleton } from '../../../../shared/components/loading-skeleton/loading-skeleton';
import { EmptyState } from '../../../../shared/components/empty-state/empty-state';
import { ErrorState } from '../../../../shared/components/error-state/error-state';

export interface InkSlice {
  category: string;
  totalAmount: number;
  percentageShare: number;
  transactionCount: number;
  monthOverMonthChangePercent: number;
  path: string;
  labelX: number;
  labelY: number;
  color: string;
  patternId: string;
  exploded: boolean;
  offsetX: number;
  offsetY: number;
}

@Component({
  selector: 'app-category-analytics',
  standalone: true,
  imports: [CurrencyPipe, DecimalPipe, LoadingSkeleton, EmptyState, ErrorState],
  templateUrl: './category-analytics.html'
})
export class CategoryAnalyticsComponent implements OnChanges {
  @Input() categories: CategoryData[] = [];
  @Input() isLoading = false;
  @Input() hasError = false;

  viewStyle = signal<'ring' | 'matrix'>('ring');
  activeIndex = signal<number | null>(null);
  slices = signal<InkSlice[]>([]);

  // Rich editorial colors inspired by the 3 references (cerulean, sage, safety orange, ochre, terracotta, slate, teal)
  private readonly palette = [
    '#3d95cf', // Cerulean blue (Ref 3 water)
    '#6fb35b', // Sage green (Ref 3 land)
    '#e85d1a', // Safety orange (Ref 1 & 2)
    '#d99b26', // Warm brass/ochre
    '#c94b38', // Terracotta crimson
    '#2d7a58', // Treasury green
    '#5e6e7d', // Drafting slate
    '#2b8a88', // Deep teal
    '#8f6b4a', // Kraft bronze
    '#3c4a57'  // Charcoal navy
  ];

  private readonly patternIds = [
    'pat-waves',
    'pat-dots',
    'pat-hatch',
    'pat-grid',
    'pat-cross',
    'pat-stripes',
    'pat-waves',
    'pat-dots',
    'pat-hatch',
    'pat-grid'
  ];

  focusedCategory = computed<CategoryData | null>(() => {
    if (this.categories.length === 0) return null;
    const idx = this.activeIndex();
    if (idx !== null && this.categories[idx]) {
      return this.categories[idx];
    }
    return this.categories[0];
  });

  focusedColor = computed<string>(() => {
    const idx = this.activeIndex() ?? 0;
    return this.getCategoryColor(idx);
  });

  ngOnChanges(): void {
    this.activeIndex.set(null);
    this.buildInkSlices();
  }

  private buildInkSlices(): void {
    if (this.categories.length === 0) {
      this.slices.set([]);
      return;
    }

    const total = this.categories.reduce((acc, c) => acc + Math.max(0, c.totalAmount), 0) || 1;
    const cx = 130;
    const cy = 130;
    const outerR = 96;
    const innerR = 46;
    const gapRad = this.categories.length > 1 ? 0.045 : 0;

    let currentAngle = -Math.PI / 2;
    const computedSlices: InkSlice[] = [];

    this.categories.forEach((cat, idx) => {
      const shareRatio = Math.max(0, cat.totalAmount) / total;
      const sweep = Math.max(shareRatio * Math.PI * 2, 0.05);
      const startAngle = currentAngle + gapRad / 2;
      const endAngle = currentAngle + sweep - gapRad / 2;
      const midAngle = (startAngle + endAngle) / 2;

      // Explode either the hovered/active slice or the 2nd largest slice slightly like Reference 3!
      const isExploded = this.activeIndex() === idx || (this.activeIndex() === null && idx === 0 && this.categories.length > 1);
      const explodeDist = isExploded ? 7 : 0;
      const offsetX = Math.cos(midAngle) * explodeDist;
      const offsetY = Math.sin(midAngle) * explodeDist;

      const path = this.describeArcSlice(cx, cy, innerR, outerR, startAngle, Math.max(startAngle + 0.02, endAngle));
      const labelR = (innerR + outerR) / 2;

      computedSlices.push({
        category: cat.category,
        totalAmount: cat.totalAmount,
        percentageShare: cat.percentageShare,
        transactionCount: cat.transactionCount,
        monthOverMonthChangePercent: cat.monthOverMonthChangePercent,
        path,
        labelX: cx + Math.cos(midAngle) * labelR,
        labelY: cy + Math.sin(midAngle) * labelR,
        color: this.getCategoryColor(idx),
        patternId: this.patternIds[idx % this.patternIds.length],
        exploded: isExploded,
        offsetX,
        offsetY
      });

      currentAngle += sweep;
    });

    this.slices.set(computedSlices);
  }

  setActiveIndex(idx: number | null): void {
    this.activeIndex.set(idx);
    this.buildInkSlices();
  }

  private describeArcSlice(
    cx: number,
    cy: number,
    rIn: number,
    rOut: number,
    startAngle: number,
    endAngle: number
  ): string {
    const clampedEnd = endAngle - startAngle >= Math.PI * 1.999 ? startAngle + Math.PI * 1.998 : endAngle;
    const largeArc = clampedEnd - startAngle > Math.PI ? 1 : 0;

    const x1 = cx + rOut * Math.cos(startAngle);
    const y1 = cy + rOut * Math.sin(startAngle);
    const x2 = cx + rOut * Math.cos(clampedEnd);
    const y2 = cy + rOut * Math.sin(clampedEnd);

    const x3 = cx + rIn * Math.cos(clampedEnd);
    const y3 = cy + rIn * Math.sin(clampedEnd);
    const x4 = cx + rIn * Math.cos(startAngle);
    const y4 = cy + rIn * Math.sin(startAngle);

    return [
      `M ${x1.toFixed(2)} ${y1.toFixed(2)}`,
      `A ${rOut} ${rOut} 0 ${largeArc} 1 ${x2.toFixed(2)} ${y2.toFixed(2)}`,
      `L ${x3.toFixed(2)} ${y3.toFixed(2)}`,
      `A ${rIn} ${rIn} 0 ${largeArc} 0 ${x4.toFixed(2)} ${y4.toFixed(2)}`,
      'Z'
    ].join(' ');
  }

  getCategoryColor(index: number): string {
    return this.palette[index % this.palette.length];
  }

  getCategoryGlyph(category: string): string {
    const key = category.toUpperCase();
    if (key.includes('DINING') || key.includes('FOOD')) return 'DIN';
    if (key.includes('GROCER')) return 'GRC';
    if (key.includes('SHOP')) return 'SHP';
    if (key.includes('TRAVEL') || key.includes('TRANS')) return 'TRV';
    if (key.includes('UTIL') || key.includes('BILL')) return 'UTL';
    if (key.includes('SUB')) return 'SUB';
    if (key.includes('ENTERTAIN')) return 'ENT';
    if (key.includes('HEALTH')) return 'HLT';
    if (key.includes('TRANSFER')) return 'XFR';
    if (key.includes('INCOME')) return 'INC';
    return key.slice(0, 3);
  }

  getMomTrendIcon(change: number): string {
    if (change > 0) return '↑';
    if (change < 0) return '↓';
    return '—';
  }

  getMomTrendClass(change: number): string {
    if (change > 5) return 'text-[#b83b2b]';
    if (change < -5) return 'text-[#2d7a58]';
    return 'text-[#5c574e]';
  }
}
