import { Component, OnInit, inject, signal } from '@angular/core';
import { ConfirmationService, MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { DrawerModule } from 'primeng/drawer';
import { ConfirmDialogModule } from 'primeng/confirmdialog';
import { ToastModule } from 'primeng/toast';
import { ProgressSpinnerModule } from 'primeng/progressspinner';
import { CustomerDTO } from '../../models/customer-dto';
import { CustomerRegistrationRequest } from '../../models/customer-registration-request';
import { CustomerService } from '../../services/customer/customer.service';
import { CustomerCardComponent } from '../customer-card/customer-card.component';
import { ManageCustomerComponent } from '../manage-customer/manage-customer.component';
import { PageLayoutComponent } from '../page-layout/page-layout.component';

@Component({
  selector: 'app-customer',
  imports: [
    ButtonModule, DrawerModule, ConfirmDialogModule, ToastModule, ProgressSpinnerModule,
    CustomerCardComponent, ManageCustomerComponent, PageLayoutComponent
  ],
  templateUrl: './customer.component.html'
})
export class CustomerComponent implements OnInit {
  private readonly customerService = inject(CustomerService);
  private readonly messageService = inject(MessageService);
  private readonly confirmationService = inject(ConfirmationService);

  readonly display = signal(false);
  readonly operation = signal<'create' | 'update'>('create');
  readonly customers = signal<CustomerDTO[]>([]);
  readonly customer = signal<CustomerRegistrationRequest>({});
  readonly loading = signal(false);

  ngOnInit(): void {
    this.findAllCustomers();
  }

  private findAllCustomers(): void {
    this.loading.set(true);
    this.customerService.findAll().subscribe({
      next: data => {
        this.customers.set(data);
        this.loading.set(false);
      },
      error: () => this.loading.set(false)
    });
  }

  save(customer: CustomerRegistrationRequest): void {
    const isCreate = this.operation() === 'create';
    const request$ = isCreate
      ? this.customerService.registerCustomer(customer)
      : this.customerService.updateCustomer(customer.id, customer);

    request$.subscribe({
      next: () => {
        this.findAllCustomers();
        this.cancel();
        this.messageService.add({
          severity: 'success',
          summary: isCreate ? 'Customer saved' : 'Customer updated',
          detail: `Customer ${customer.name} was successfully ${isCreate ? 'saved' : 'updated'}`
        });
      }
    });
  }

  deleteCustomer(customer: CustomerDTO): void {
    this.confirmationService.confirm({
      header: 'Delete customer',
      message: `Are you sure you want to delete ${customer.name}? You can't undo this action afterwards`,
      accept: () => {
        this.customerService.deleteCustomer(customer.id).subscribe({
          next: () => {
            this.findAllCustomers();
            this.messageService.add({
              severity: 'success',
              summary: 'Customer deleted',
              detail: `Customer ${customer.name} was successfully deleted`
            });
          }
        });
      }
    });
  }

  updateCustomer(customerDTO: CustomerDTO): void {
    this.customer.set({ ...customerDTO });
    this.operation.set('update');
    this.display.set(true);
  }

  createCustomer(): void {
    this.customer.set({});
    this.operation.set('create');
    this.display.set(true);
  }

  cancel(): void {
    this.display.set(false);
    this.customer.set({});
    this.operation.set('create');
  }
}
