import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, OnInit, signal } from '@angular/core';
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

/** A new resource at /admin/resources/new, or an existing one. */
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
export class ResourceEdit implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly api = inject(Api);
  private readonly router = inject(Router);
  private readonly snack = inject(MatSnackBar);

  readonly id = input.required<string>();

  private readonly required = [Validators.required, Validators.pattern(/\S/)];
  protected readonly form = new FormGroup({
    name: new FormControl('', { nonNullable: true, validators: this.required }),
    type: new FormControl<ResourceType>('ROOM', { nonNullable: true }),
    location: new FormControl('', { nonNullable: true, validators: this.required }),
    capacity: new FormControl(4, {
      nonNullable: true,
      validators: [Validators.required, Validators.min(1), Validators.max(1000)],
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

  protected get isNew(): boolean {
    return this.id() === 'new';
  }

  ngOnInit(): void {
    this.load();
  }

  /** Also used to throw away a stale edit and start from what is saved now. */
  protected load(): void {
    if (this.isNew) {
      return;
    }
    this.loading.set(true);
    this.loadError.set(null);
    this.http
      .get<AdminResource>(`/api/admin/resources/${encodeURIComponent(this.id())}`)
      .subscribe({
        next: ({ resource, upcomingBookings }) => {
          this.form.reset(resource);
          this.version = resource.version;
          this.upcoming.set(upcomingBookings);
          this.problem.set('');
          this.conflict.set(false);
          this.loading.set(false);
        },
        error: (e) => {
          this.loadError.set(e);
          this.loading.set(false);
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
    const details = { ...this.form.getRawValue(), version: this.version };
    this.api.saveResource(this.isNew ? null : Number(this.id()), details).subscribe({
      next: ({ resource }) => {
        this.snack.open(`Saved ${resource.name}.`, 'Dismiss', { duration: 6000 });
        void this.router.navigate(['/admin/resources']);
      },
      error: (e: HttpErrorResponse) => {
        this.saving.set(false);
        this.problem.set(errorMessage(e));
        this.conflict.set(e.status === 409 && !this.isNew);
        for (const [field, message] of Object.entries(fieldErrors(e))) {
          this.form.get(field)?.setErrors({ server: message });
          this.form.get(field)?.markAsTouched();
        }
      },
    });
  }
}
