import { Component } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../../../core/services/auth.service';
import { EditorialMascot } from '../../../shared/components/editorial-mascot/editorial-mascot';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [FormsModule, RouterLink, EditorialMascot],
  templateUrl: './login.html',
  styleUrl: './login.css'
})
export class Login {
  email = '';
  password = '';
  errorMessage = '';
  isLoading = false;

  readonly demoEmail = 'demo@spendtrace.app';
  readonly demoPassword = 'SpendTraceDemo2026!';

  constructor(private authService: AuthService, private router: Router) {}

  fillDemoCredentials(): void {
    this.email = this.demoEmail;
    this.password = this.demoPassword;
    this.errorMessage = '';
  }

  onSubmit(): void {
    if (!this.email || !this.password) {
      this.errorMessage = 'Please enter both email and password.';
      return;
    }

    this.isLoading = true;
    this.errorMessage = '';

    this.authService.login({ email: this.email, password: this.password }).subscribe({
      next: () => {
        this.isLoading = false;
        this.router.navigate(['/dashboard']);
      },
      error: (err) => {
        this.isLoading = false;
        this.errorMessage = err.error?.message || 'Login failed. Please check your credentials.';
      }
    });
  }
}
