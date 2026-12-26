import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject, Injectable, signal } from '@angular/core';
import Keycloak from 'keycloak-js';
import { from, switchMap } from 'rxjs';

/** Single sign-on through Keycloak, using the authorization code flow with PKCE. */
@Injectable({ providedIn: 'root' })
export class Auth {
  private readonly keycloak = new Keycloak({
    url: 'http://localhost:8180',
    realm: 'booking',
    clientId: 'booking-web',
  });

  /** True when the sign-in service could not be used. */
  readonly failed = signal(false);

  /** Runs before the first screen. Sends the visitor to Keycloak if they are not signed in. */
  async signIn(): Promise<void> {
    try {
      await this.keycloak.init({
        onLoad: 'login-required',
        pkceMethod: 'S256',
        checkLoginIframe: false,
      });
    } catch {
      this.failed.set(true);
    }
  }

  get name(): string {
    return (this.keycloak.tokenParsed?.['name'] as string | undefined) ?? '';
  }

  // These only decide what the screen offers. The API checks every request itself.
  get isAdmin(): boolean {
    return this.hasRole('ADMIN');
  }

  get managesBookings(): boolean {
    return this.isAdmin || this.hasRole('MANAGER');
  }

  /** A token with at least 30 seconds left. An ended session sends the visitor back to sign in. */
  async token(): Promise<string> {
    try {
      await this.keycloak.updateToken(30);
    } catch {
      throw new HttpErrorResponse({ status: 0 });
    }
    return this.keycloak.token!;
  }

  signOut(): Promise<void> {
    // Nothing half-typed should be waiting for whoever uses this tab next.
    sessionStorage.clear();
    return this.keycloak.logout({ redirectUri: `${location.origin}/` });
  }

  private hasRole(role: string): boolean {
    return this.keycloak.realmAccess?.roles.includes(role) ?? false;
  }
}

export const authInterceptor: HttpInterceptorFn = (request, next) => {
  // Only our own API ever sees the token.
  if (!request.url.startsWith('/api/')) {
    return next(request);
  }
  return from(inject(Auth).token()).pipe(
    switchMap((token) => next(request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }))),
  );
};
