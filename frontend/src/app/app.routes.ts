import { inject } from '@angular/core';
import { CanActivateFn, Router, Routes } from '@angular/router';
import { Auth } from './core/auth';
import { Find } from './pages/find';

const adminOnly: CanActivateFn = () => inject(Auth).isAdmin || inject(Router).parseUrl('/');

export const routes: Routes = [
  { path: '', title: 'Find a room · Facility booking', component: Find },
  {
    path: 'bookings',
    title: 'Bookings · Facility booking',
    loadComponent: () => import('./pages/bookings').then((m) => m.Bookings),
  },
  {
    path: 'admin/resources',
    title: 'Resources · Facility booking',
    canActivate: [adminOnly],
    loadComponent: () => import('./pages/resources').then((m) => m.Resources),
  },
  {
    path: 'admin/resources/new',
    title: 'Add resource · Facility booking',
    canActivate: [adminOnly],
    loadComponent: () => import('./pages/resource-edit').then((m) => m.ResourceEdit),
  },
  {
    path: 'admin/resources/:id',
    title: 'Edit resource · Facility booking',
    canActivate: [adminOnly],
    loadComponent: () => import('./pages/resource-edit').then((m) => m.ResourceEdit),
  },
  {
    path: 'admin/usage',
    title: 'Usage · Facility booking',
    canActivate: [adminOnly],
    loadComponent: () => import('./pages/usage').then((m) => m.UsagePage),
  },
  {
    path: 'admin/audit',
    title: 'Audit log · Facility booking',
    canActivate: [adminOnly],
    loadComponent: () => import('./pages/audit').then((m) => m.AuditLog),
  },
  {
    path: '**',
    title: 'Page not found · Facility booking',
    loadComponent: () => import('./pages/not-found').then((m) => m.NotFound),
  },
];
