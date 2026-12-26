import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, input, OnChanges, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatCheckbox } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatProgressBar } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Router, RouterLink } from '@angular/router';
import { Api } from '../core/api';
import { errorMessage, fieldErrors } from '../core/errors';
import { AdminResource, ResourceType } from '../core/models';
import { LoadError } from '../ui/load-error';

/** A new resource, or an existing one. */
@Component({
  selector: 'app-resource-edit',
  imports: [
    ReactiveFormsModule,
    MatFormFieldModule,
    MatInput,
    MatSelectModule,
    MatCheckbox,
    MatButton,
    MatProgressBar,
    RouterLink,
    LoadError,
  ],
  templateUrl: './resource-edit.html',
  styles: `
    form {
      display: grid;
      max-width: 34rem;
      gap: 4px;
    }
    .actions {
      display: flex;
      gap: 8px;
      margin-top: 12px;
    }
  `,
})
export class ResourceEdit implements OnChanges {
  private readonly http = inject(HttpClient);
  private readonly api = inject(Api);
  private readonly router = inject(Router);
  private readonly snack = inject(MatSnackBar);

  /** Absent at /admin/resources/new. */
  readonly id = input<string>();

  private readonly required = [Validators.required, Validators.pattern(/\S/)];
  protected readonly form = new FormGroup({
    name: new FormControl('', { nonNullable: true, validators: this.required }),
    type: new FormControl<ResourceType>('ROOM', { nonNullable: true }),
    location: new FormControl('', { nonNullable: true, validators: this.required }),
    capacity: new FormControl(4, {
      nonNullable: true,
      validators: [
        Validators.required,
        Validators.min(1),
        Validators.max(1000),
        Validators.pattern(/^\d+$/),
      ],
    }),
    description: new FormControl('', { nonNullable: true }),
    active: new FormControl(true, { nonNullable: true }),
  });

  protected readonly loading = signal(false);
  protected readonly loadError = signal<unknown>(null);
  protected readonly upcoming = signal(0);
  protected readonly problem = signal('');
  protected readonly conflict = signal(false);
  protected readonly saving = signal(false);
  private version = 0;
  private gone = false;

  protected get isNew(): boolean {
    return this.id() === undefined;
  }

  constructor() {
    inject(DestroyRef).onDestroy(() => (this.gone = true));
  }

  /** The router reuses this component when only the id in the address changes. */
  ngOnChanges(): void {
    this.form.reset();
    this.upcoming.set(0);
    this.problem.set('');
    this.conflict.set(false);
    this.saving.set(false);
    this.load();
  }

  /** Throws away a stale edit and starts from what is saved now. */
  protected loadSaved(): void {
    document.querySelector<HTMLElement>('main h1')?.focus();
    this.load();
  }

  protected load(): void {
    const id = this.id();
    if (id === undefined) {
      return;
    }
    this.loading.set(true);
    this.loadError.set(null);
    this.http.get<AdminResource>(`/api/admin/resources/${encodeURIComponent(id)}`).subscribe({
      next: ({ resource, upcomingBookings }) => {
        if (this.id() !== id) {
          return;
        }
        this.form.reset(resource);
        this.version = resource.version;
        this.upcoming.set(upcomingBookings);
        this.problem.set('');
        this.conflict.set(false);
        this.loading.set(false);
      },
      error: (e) => {
        if (this.id() === id) {
          this.loadError.set(e);
          this.loading.set(false);
        }
      },
    });
  }

  protected save(): void {
    if (this.form.invalid || this.saving()) {
      this.form.markAllAsTouched();
      return;
    }
    this.saving.set(true);
    this.problem.set('');
    this.conflict.set(false);
    const id = this.id();
    const details = { ...this.form.getRawValue(), version: this.version };
    const stillHere = () => !this.gone && this.id() === id;
    this.api.saveResource(id === undefined ? null : Number(id), details).subscribe({
      next: ({ resource }) => {
        this.snack.open(`Saved ${resource.name}.`, 'Dismiss', { duration: 6000 });
        if (stillHere()) {
          void this.router.navigate(['/admin/resources']);
        }
      },
      error: (e: HttpErrorResponse) => {
        if (!stillHere()) {
          this.snack.open(`${details.name} was not saved. ${errorMessage(e)}`, 'Dismiss');
          return;
        }
        const fields = Object.entries(fieldErrors(e));
        this.saving.set(false);
        this.problem.set(errorMessage(e));
        // A conflict that names a field is a duplicate, not a newer version to load.
        this.conflict.set(e.status === 409 && id !== undefined && !fields.length);
        for (const [field, message] of fields) {
          this.form.get(field)?.setErrors({ server: message });
          this.form.get(field)?.markAsTouched();
        }
      },
    });
  }
}
