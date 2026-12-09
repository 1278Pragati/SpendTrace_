import { Component, ElementRef, Input, OnChanges, SimpleChanges, ViewChild, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { AiService, AiFinancialNarrative } from '../../../../core/services/ai.service';
import { LoadingSkeleton } from '../../../../shared/components/loading-skeleton/loading-skeleton';
import { EditorialMascot } from '../../../../shared/components/editorial-mascot/editorial-mascot';

export interface TextSegment {
  text: string;
  bold: boolean;
  numeric?: boolean;
}

export interface FormattedBlock {
  type: 'paragraph' | 'list';
  segments?: TextSegment[];
  items?: TextSegment[][];
}

export interface DiaryChatMessage {
  role: 'user' | 'assistant';
  text: string;
  blocks?: FormattedBlock[];
  ragMode?: string;
  sources?: string[];
}

@Component({
  selector: 'app-ai-money-story',
  standalone: true,
  imports: [FormsModule, LoadingSkeleton, EditorialMascot],
  templateUrl: './ai-money-story.html'
})
export class AiMoneyStoryComponent implements OnChanges {
  @Input() startDate = '';
  @Input() endDate = '';
  @Input() statementId: number | null = null;
  @Input() scopeTitle = '';
  @Input() refreshTrigger = 0;
  @Input() fullChatMode = false;

  @ViewChild('chatScrollContainer') chatScrollContainer?: ElementRef<HTMLDivElement>;

  includeHistory = signal(false);
  story = signal<AiFinancialNarrative | null>(null);
  isLoadingStory = signal(false);
  storyError = signal(false);

  question = '';
  messages = signal<DiaryChatMessage[]>([]);
  isAsking = signal(false);
  chatError = signal('');

  readonly statementPrompts = [
    'How do you feel about my spending here?',
    'Where am I leaking small spends?',
    'Compare weekend vs weekday habits',
    'What are my top merchants?'
  ];

  readonly cumulativePrompts = [
    'How do you feel about my spending nature?',
    'Where am I leaking small spends?',
    'Compare weekend vs weekday habits',
    'How can I save more?',
    'What are my top merchants?'
  ];

  constructor(private aiService: AiService) {}

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['statementId'] || changes['startDate'] || changes['endDate'] || changes['refreshTrigger']) {
      if (changes['statementId']) {
        this.includeHistory.set(false);
        this.messages.set([]);
      } else if (changes['startDate'] || changes['endDate']) {
        this.messages.set([]);
      }
      this.loadStory();
    }
  }

  toggleIncludeHistory(enable: boolean): void {
    if (this.includeHistory() === enable) return;
    this.includeHistory.set(enable);
    this.loadStory();
  }

  get activePrompts(): string[] {
    if (this.statementId != null && this.includeHistory()) {
      return [
        'Compare this statement with my older history',
        'How does this compare to my usual habits?',
        'Where am I leaking small spends?',
        'How can I save more?'
      ];
    }
    return this.statementId != null ? this.statementPrompts : this.cumulativePrompts;
  }

  loadStory(forceRefresh = false): void {
    this.isLoadingStory.set(true);
    this.storyError.set(false);

    this.aiService.getMoneyStory(
      this.startDate || undefined,
      this.endDate || undefined,
      this.statementId,
      this.includeHistory(),
      forceRefresh
    ).subscribe({
      next: (res) => {
        this.story.set(res);
        this.isLoadingStory.set(false);
      },
      error: () => {
        this.storyError.set(true);
        this.isLoadingStory.set(false);
      }
    });
  }

  askPrompt(prompt: string): void {
    this.question = prompt;
    this.askAssistant();
  }

  askAssistant(): void {
    const trimmed = this.question.trim();
    if (!trimmed || this.isAsking()) return;

    this.isAsking.set(true);
    this.chatError.set('');
    this.messages.update(m => [...m, { role: 'user', text: trimmed }]);
    this.question = '';

    this.aiService.askAssistant(
      trimmed,
      this.startDate || undefined,
      this.endDate || undefined,
      this.statementId,
      this.includeHistory()
    ).subscribe({
      next: (res) => {
        this.messages.update(m => [
          ...m,
          {
            role: 'assistant',
            text: res.answer,
            blocks: this.parseFormattedBlocks(res.answer),
            ragMode: res.ragMode,
            sources: res.sources
          }
        ]);
        this.isAsking.set(false);
        setTimeout(() => this.scrollChatToBottom(), 30);
      },
      error: (err) => {
        this.chatError.set(err.error?.message || 'Unable to get assistant response.');
        this.isAsking.set(false);
      }
    });
    setTimeout(() => this.scrollChatToBottom(), 30);
  }

  private scrollChatToBottom(): void {
    const el = this.chatScrollContainer?.nativeElement;
    if (el) {
      el.scrollTop = el.scrollHeight;
    }
  }

  parseFormattedBlocks(raw: string): FormattedBlock[] {
    if (!raw) return [];
    const normalized = raw
      .replace(/\r\n/g, '\n')
      .replace(/(^|\s)•\s+/g, '\n- ')
      .replace(/([:.!?])\s+\*\s+(?=\*\*|[A-Z0-9₹])/g, '$1\n- ')
      .replace(/^\s*#{1,4}\s+/gm, '')
      .trim();

    const lines = normalized.split('\n');
    const blocks: FormattedBlock[] = [];
    let currentList: TextSegment[][] = [];

    const flushList = () => {
      if (currentList.length > 0) {
        blocks.push({ type: 'list', items: currentList });
        currentList = [];
      }
    };

    for (const rawLine of lines) {
      const line = rawLine.trim();
      if (!line) {
        flushList();
        continue;
      }
      const bulletMatch = line.match(/^(?:[-*]|\d+[.)])\s+(.*)$/);
      if (bulletMatch) {
        currentList.push(this.parseInlineSegments(bulletMatch[1]));
      } else {
        flushList();
        blocks.push({ type: 'paragraph', segments: this.parseInlineSegments(line) });
      }
    }
    flushList();
    return blocks;
  }

  private parseInlineSegments(text: string): TextSegment[] {
    const segments: TextSegment[] = [];
    const boldRegex = /\*\*(.+?)\*\*/g;
    let lastIndex = 0;
    let match: RegExpExecArray | null;

    const pushWithNumerics = (chunk: string, bold: boolean) => {
      const numRegex = /(₹[\d,]+(?:\.\d+)?|\b\d+(?:\.\d+)?%)/g;
      let numLast = 0;
      let numMatch: RegExpExecArray | null;
      while ((numMatch = numRegex.exec(chunk)) !== null) {
        if (numMatch.index > numLast) {
          segments.push({ text: chunk.slice(numLast, numMatch.index), bold, numeric: false });
        }
        segments.push({ text: numMatch[1], bold, numeric: true });
        numLast = numRegex.lastIndex;
      }
      if (numLast < chunk.length) {
        segments.push({ text: chunk.slice(numLast), bold, numeric: false });
      }
    };

    while ((match = boldRegex.exec(text)) !== null) {
      if (match.index > lastIndex) {
        pushWithNumerics(text.slice(lastIndex, match.index), false);
      }
      pushWithNumerics(match[1], true);
      lastIndex = boldRegex.lastIndex;
    }
    if (lastIndex < text.length) {
      pushWithNumerics(text.slice(lastIndex), false);
    }
    return segments.length > 0 ? segments : [{ text, bold: false, numeric: false }];
  }

  formatRagMode(mode?: string): string {
    switch (mode) {
      case 'CURRENT_STATEMENT_ONLY': return 'This Statement';
      case 'STATEMENT_PLUS_HISTORY_COMPARISON': return 'This Statement + Past History';
      case 'CUMULATIVE_HISTORY_RAG': return 'All History';
      default: return '';
    }
  }
}
