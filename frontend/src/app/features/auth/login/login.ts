import {
  AfterViewInit,
  Component,
  ElementRef,
  NgZone,
  OnDestroy,
  OnInit,
  ViewChild,
  signal
} from '@angular/core';
import { Router } from '@angular/router';
import { AuthConfig, AuthService } from '../../../core/services/auth.service';
import { EditorialMascot } from '../../../shared/components/editorial-mascot/editorial-mascot';

interface GoogleCredentialResponse {
  credential?: string;
}

interface GoogleIdentityAccounts {
  id: {
    initialize: (config: {
      client_id: string;
      callback: (response: GoogleCredentialResponse) => void;
      auto_select?: boolean;
      cancel_on_tap_outside?: boolean;
    }) => void;
    renderButton: (
      parent: HTMLElement,
      options: {
        type?: 'standard' | 'icon';
        theme?: 'outline' | 'filled_blue' | 'filled_black';
        size?: 'large' | 'medium' | 'small';
        text?: 'signin_with' | 'signup_with' | 'continue_with' | 'signin';
        shape?: 'rectangular' | 'pill' | 'circle' | 'square';
        logo_alignment?: 'left' | 'center';
        width?: number;
      }
    ) => void;
  };
}

declare global {
  interface Window {
    google?: {
      accounts?: GoogleIdentityAccounts;
    };
  }
}

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [EditorialMascot],
  templateUrl: './login.html',
  styleUrl: './login.css'
})
export class Login implements OnInit, AfterViewInit, OnDestroy {
  @ViewChild('googleButtonContainer') googleButtonContainer?: ElementRef<HTMLDivElement>;

  errorMessage = signal('');
  isLoading = signal(false);
  isConfigLoading = signal(true);
  googleUnavailable = signal(false);
  authConfig = signal<AuthConfig | null>(null);

  private retryTimer?: ReturnType<typeof setTimeout>;
  private retryCount = 0;
  private readonly maxRetries = 25;
  private viewReady = false;
  private googleInitialized = false;

  constructor(
    private authService: AuthService,
    private router: Router,
    private ngZone: NgZone
  ) {}

  ngOnInit(): void {
    if (this.authService.isLoggedIn()) {
      this.router.navigate(['/dashboard']);
      return;
    }

    this.authService.getAuthConfig().subscribe({
      next: (config) => {
        this.authConfig.set(config);
        this.isConfigLoading.set(false);
        this.tryRenderGoogleButton();
      },
      error: () => {
        this.isConfigLoading.set(false);
        this.errorMessage.set('Could not load sign-in configuration. Please make sure the server is running.');
      }
    });
  }

  ngAfterViewInit(): void {
    this.viewReady = true;
    this.tryRenderGoogleButton();
  }

  ngOnDestroy(): void {
    if (this.retryTimer) {
      clearTimeout(this.retryTimer);
    }
  }

  signInWithDemo(): void {
    this.isLoading.set(true);
    this.errorMessage.set('');

    this.authService.loginDemo().subscribe({
      next: () => {
        this.isLoading.set(false);
        this.router.navigate(['/dashboard']);
      },
      error: (err) => {
        this.isLoading.set(false);
        this.errorMessage.set(err.error?.message || 'Demo sign-in is currently unavailable.');
      }
    });
  }

  private tryRenderGoogleButton(): void {
    const config = this.authConfig();
    if (!this.viewReady || !config?.googleClientId || this.googleInitialized) {
      return;
    }

    const container = this.googleButtonContainer?.nativeElement;
    if (!container) {
      this.scheduleRetry();
      return;
    }

    const googleId = window.google?.accounts?.id;
    if (!googleId) {
      this.scheduleRetry();
      return;
    }

    this.googleUnavailable.set(false);
    this.googleInitialized = true;

    googleId.initialize({
      client_id: config.googleClientId,
      auto_select: false,
      cancel_on_tap_outside: true,
      callback: (response: GoogleCredentialResponse) => {
        this.ngZone.run(() => this.handleGoogleCredential(response));
      }
    });

    const measuredWidth = Math.floor(container.clientWidth || 340);
    const buttonWidth = Math.max(220, Math.min(400, measuredWidth));

    container.innerHTML = '';
    googleId.renderButton(container, {
      type: 'standard',
      theme: 'outline',
      size: 'large',
      text: 'continue_with',
      shape: 'rectangular',
      logo_alignment: 'left',
      width: buttonWidth
    });
  }

  private scheduleRetry(): void {
    if (this.retryCount >= this.maxRetries) {
      this.googleUnavailable.set(true);
      return;
    }
    this.retryCount++;
    this.retryTimer = setTimeout(() => this.tryRenderGoogleButton(), 200);
  }

  private handleGoogleCredential(response: GoogleCredentialResponse): void {
    const idToken = response?.credential;
    if (!idToken) {
      this.errorMessage.set('Google did not return a sign-in token. Please try again.');
      return;
    }

    this.isLoading.set(true);
    this.errorMessage.set('');

    this.authService.loginWithGoogle(idToken).subscribe({
      next: () => {
        this.isLoading.set(false);
        this.router.navigate(['/dashboard']);
      },
      error: (err) => {
        this.isLoading.set(false);
        this.errorMessage.set(err.error?.message || 'Google sign-in failed. Please try again.');
      }
    });
  }
}
