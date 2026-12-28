import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { Notification, Page } from '../../models/notification';
import { environment } from '../../../environments/environment';

@Injectable({ providedIn: 'root' })
export class NotificationService {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.notificationApiUrl}/api/v1/notifications`;

  /** Accepts either a plain JSON array or a Spring `Page` ({ content: [...] }). */
  findAll(): Observable<Notification[]> {
    return this.http
      .get<Notification[] | Page<Notification>>(this.url)
      .pipe(map(body => (Array.isArray(body) ? body : body?.content ?? [])));
  }
}
