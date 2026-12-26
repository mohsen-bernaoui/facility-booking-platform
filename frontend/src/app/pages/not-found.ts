import { Component } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-not-found',
  imports: [RouterLink, MatButton],
  template: `
    <h1 tabindex="-1">Page not found</h1>
    <p>That address does not match anything here.</p>
    <a matButton="filled" routerLink="/">Find a room</a>
  `,
})
export class NotFound {}
