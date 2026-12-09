import { Component, Output, EventEmitter, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { AnalyticsService, StatementResponse } from '../../../../core/services/analytics.service';

@Component({
  selector: 'app-statement-upload',
  standalone: true,
  imports: [FormsModule],
  templateUrl: './statement-upload.html'
})
export class StatementUpload {
  @Output() uploadComplete = new EventEmitter<StatementResponse>();

  isDragging = signal(false);
  isUploading = signal(false);
  uploadError = signal('');
  uploadSuccess = signal('');
  uploadedFileName = signal('');

  needsPassword = signal(false);
  pdfPassword = '';
  private pendingFile: File | null = null;

  constructor(private analyticsService: AnalyticsService) {}

  openFilePicker(fileInput: HTMLInputElement): void {
    if (this.isUploading()) return;
    fileInput.value = '';
    fileInput.click();
  }

  onDragOver(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    this.isDragging.set(true);
  }

  onDragLeave(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    this.isDragging.set(false);
  }

  onDrop(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    this.isDragging.set(false);

    const files = event.dataTransfer?.files;
    if (files && files.length > 0) {
      this.processFile(files[0]);
    }
  }

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (input.files && input.files.length > 0) {
      this.processFile(input.files[0]);
      input.value = '';
    }
  }

  submitWithPassword(): void {
    if (!this.pendingFile || !this.pdfPassword.trim()) return;
    this.uploadFile(this.pendingFile, this.pdfPassword);
  }

  cancelPasswordPrompt(): void {
    this.needsPassword.set(false);
    this.pdfPassword = '';
    this.pendingFile = null;
    this.uploadError.set('');
  }

  private processFile(file: File): void {
    const allowedTypes = ['application/pdf', 'text/csv', 'application/vnd.ms-excel'];
    const allowedExtensions = ['.pdf', '.csv'];
    const maxSize = 10 * 1024 * 1024;

    const fileName = file.name.toLowerCase();
    const hasValidExtension = allowedExtensions.some(ext => fileName.endsWith(ext));

    if (!hasValidExtension && !allowedTypes.includes(file.type)) {
      this.uploadError.set('Please upload a PDF or CSV file.');
      return;
    }

    if (file.size > maxSize) {
      this.uploadError.set('File size exceeds 10MB limit.');
      return;
    }

    this.pendingFile = file;
    this.needsPassword.set(false);
    this.pdfPassword = '';
    this.uploadFile(file);
  }

  private uploadFile(file: File, password?: string): void {
    this.isUploading.set(true);
    this.uploadError.set('');
    this.uploadSuccess.set('');
    this.uploadedFileName.set(file.name);

    this.analyticsService.uploadStatement(file, password).subscribe({
      next: (response) => {
        this.isUploading.set(false);
        if (response.duplicateStatement) {
          this.uploadSuccess.set(
            `Identical file already imported — opened existing "${response.fileName}" without duplicating transactions.`
          );
        } else if (response.skippedDuplicateCount && response.skippedDuplicateCount > 0) {
          this.uploadSuccess.set(
            `Imported ${response.importedCount ?? response.transactionCount ?? 0} new transactions (skipped ${response.skippedDuplicateCount} overlapping duplicates).`
          );
        } else {
          this.uploadSuccess.set('Statement imported with private details removed, arranged chronologically, and analyzed.');
        }
        this.needsPassword.set(false);
        this.pdfPassword = '';
        this.pendingFile = null;
        this.uploadComplete.emit(response);
        setTimeout(() => this.uploadSuccess.set(''), 6000);
      },
      error: (err) => {
        this.isUploading.set(false);
        const msg: string = err.error?.message || 'Failed to upload statement. Please try again.';
        if (msg.startsWith('PDF_PASSWORD_REQUIRED:')) {
          this.needsPassword.set(true);
          this.uploadError.set(msg.replace('PDF_PASSWORD_REQUIRED:', '').trim());
        } else if (msg.startsWith('DUPLICATE_TRANSACTIONS:')) {
          this.uploadError.set(msg.replace('DUPLICATE_TRANSACTIONS:', '').trim());
          this.uploadedFileName.set('');
        } else {
          this.uploadError.set(msg);
          this.uploadedFileName.set('');
        }
      }
    });
  }
}
