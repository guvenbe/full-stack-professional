import { Component, computed, input, output } from '@angular/core';
import { CardModule } from 'primeng/card';
import { BadgeModule } from 'primeng/badge';
import { ButtonModule } from 'primeng/button';
import { CustomerDTO } from '../../models/customer-dto';

@Component({
  selector: 'app-customer-card',
  imports: [CardModule, BadgeModule, ButtonModule],
  templateUrl: './customer-card.component.html',
  styleUrl: './customer-card.component.scss'
})
export class CustomerCardComponent {
  readonly customer = input.required<CustomerDTO>();
  readonly customerIndex = input(0);

  readonly delete = output<CustomerDTO>();
  readonly update = output<CustomerDTO>();

  readonly customerImage = computed(() => {
    const gender = this.customer().gender === 'MALE' ? 'men' : 'women';
    return `https://randomuser.me/api/portraits/${gender}/${this.customerIndex()}.jpg`;
  });
}
