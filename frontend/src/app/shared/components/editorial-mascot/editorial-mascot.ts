import { Component, Input } from '@angular/core';

@Component({
  selector: 'app-editorial-mascot',
  standalone: true,
  template: `
    <svg
      [attr.width]="size"
      [attr.height]="size"
      viewBox="0 0 88 84"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      class="shrink-0 select-none"
      aria-hidden="true"
    >
      <!-- Subtle ground shadow -->
      <ellipse cx="44" cy="77" rx="22" ry="3.5" fill="#141514" fill-opacity="0.14" />

      <!-- Legs -->
      <rect x="25" y="57" width="6.5" height="17" rx="1" fill="#c74e2d" stroke="#141514" stroke-width="2.2" />
      <rect x="36" y="57" width="6.5" height="17" rx="1" fill="#9c381f" stroke="#141514" stroke-width="2.2" />
      <rect x="47" y="57" width="6.5" height="17" rx="1" fill="#c74e2d" stroke="#141514" stroke-width="2.2" />
      <rect x="58" y="57" width="6.5" height="17" rx="1" fill="#9c381f" stroke="#141514" stroke-width="2.2" />

      <!-- Left Arm -->
      @if (mood === 'thinking') {
        <path d="M19 41 L8 35 L11 29 L21 34" fill="#d96b47" stroke="#141514" stroke-width="2.2" stroke-linejoin="round" />
      } @else {
        <path d="M19 42 L7 47 L10 53 L21 48" fill="#d96b47" stroke="#141514" stroke-width="2.2" stroke-linejoin="round" />
      }

      <!-- Right Arm waving / pointing -->
      @if (mood === 'happy' || mood === 'curious') {
        <path d="M68 41 L79 27 L84 32 L70 48" fill="#d96b47" stroke="#141514" stroke-width="2.2" stroke-linejoin="round" />
      } @else {
        <path d="M68 42 L80 46 L78 52 L67 48" fill="#d96b47" stroke="#141514" stroke-width="2.2" stroke-linejoin="round" />
      }

      <!-- Main Ledger Block Body -->
      <rect x="19" y="18" width="50" height="40" rx="2" fill="#d96543" stroke="#141514" stroke-width="2.5" />
      <!-- Subtle paper highlight band -->
      <rect x="22" y="21" width="44" height="6" fill="#e58062" fill-opacity="0.45" />

      <!-- Face Expressions -->
      @if (mood === 'happy') {
        <!-- Happy arc eyes -->
        <path d="M29 37 L34 31 L39 37" stroke="#141514" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" />
        <path d="M50 37 L55 31 L60 37" stroke="#141514" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" />
        <!-- Smile -->
        <path d="M40 43 Q44.5 48 49 43" stroke="#141514" stroke-width="2.5" stroke-linecap="round" fill="none" />
      } @else if (mood === 'thinking') {
        <!-- Focused eyes -->
        <circle cx="34" cy="34" r="2.6" fill="#141514" />
        <circle cx="55" cy="34" r="2.6" fill="#141514" />
        <line x1="29" y1="28" x2="38" y2="29.5" stroke="#141514" stroke-width="2" stroke-linecap="round" />
        <line x1="51" y1="29.5" x2="60" y2="28" stroke="#141514" stroke-width="2" stroke-linecap="round" />
        <line x1="40" y1="45" x2="49" y2="44" stroke="#141514" stroke-width="2.3" stroke-linecap="round" />
      } @else if (mood === 'empty') {
        <!-- Gentle wide-eyed curious look -->
        <circle cx="34" cy="35" r="2.5" fill="#141514" />
        <circle cx="55" cy="35" r="2.5" fill="#141514" />
        <circle cx="44.5" cy="45" r="2.5" stroke="#141514" stroke-width="2.2" fill="none" />
      } @else {
        <!-- Curious / alert -->
        <path d="M29 36 L34 31 L39 36" stroke="#141514" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />
        <circle cx="55" cy="34" r="2.6" fill="#141514" />
        <path d="M41 44 Q45 47 49 43.5" stroke="#141514" stroke-width="2.3" stroke-linecap="round" fill="none" />
      }
    </svg>
  `
})
export class EditorialMascot {
  @Input() mood: 'happy' | 'curious' | 'thinking' | 'empty' = 'happy';
  @Input() size = 72;
}
