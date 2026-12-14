import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { TimelineModule } from 'primeng/timeline';
import { CardModule } from 'primeng/card';
import { TagModule } from 'primeng/tag';
import { ButtonModule } from 'primeng/button';
import { MessageModule } from 'primeng/message';
import { ProgressSpinnerModule } from 'primeng/progressspinner';
import { Notification, NotificationType } from '../../models/notification';
import { NotificationService } from '../../services/notification/notification.service';
import { PageLayoutComponent } from '../page-layout/page-layout.component';

interface TypeMeta {
  label: string;
  icon: string;
  color: string;
  severity: 'success' | 'info' | 'danger';
}

// Keyed by the notification-service's NotificationType (the REST contract), not the Kafka event type.
export const TYPE_META: Record<NotificationType, TypeMeta> = {
  WELCOME: { label: 'Registered', icon: 'pi pi-user-plus', color: '#22c55e', severity: 'success' },
  PROFILE_UPDATED: { label: 'Updated', icon: 'pi pi-pencil', color: '#3b82f6', severity: 'info' },
  GOODBYE: { label: 'Deleted', icon: 'pi pi-trash', color: '#ef4444', severity: 'danger' }
};

@Component({
  selector: 'app-activity',
  imports: [
    DatePipe, TimelineModule, CardModule, TagModule, ButtonModule, MessageModule, ProgressSpinnerModule,
    PageLayoutComponent
  ],
  templateUrl: './activity.component.html',
  styleUrl: './activity.component.scss'
})
export class ActivityComponent implements OnInit {
  private readonly notificationService = inject(NotificationService);

  readonly notifications = signal<Notification[]>([]);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);

  /** Newest first. */
  readonly timeline = computed(() =>
    [...this.notifications()].sort((a, b) => Date.parse(b.sentAt) - Date.parse(a.sentAt))
  );

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.notificationService.findAll().subscribe({
      next: notifications => {
        this.notifications.set(notifications);
        this.loading.set(false);
      },
      error: (err: HttpErrorResponse) => {
        this.loading.set(false);
        this.error.set(`Could not load activity (${err.status || 'network error'})`);
      }
    });
  }

  meta(type: NotificationType): TypeMeta {
    return TYPE_META[type] ?? { label: type, icon: 'pi pi-envelope', color: '#64748b', severity: 'info' };
  }
}
