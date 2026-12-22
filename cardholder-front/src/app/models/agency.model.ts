import { CardholderCard } from './cardholder.model';
import { Role } from './auth.model';

export interface BankUser {
  id: string;
  phoneNumber: string;
  firstName: string;
  lastName: string;
  email: string | null;
  role: Role;
  status: 'ACTIVE' | 'BLOCKED';
  mustChangePassword: boolean;
  createdAt: string;
}

export interface NewUser {
  phoneNumber: string;
  firstName: string;
  lastName: string;
  email: string | null;
  nationalId: string;
  role: Role;
}

/** Le mot de passe provisoire n'est renvoyé qu'ici, une seule fois. */
export interface CreatedUser {
  user: BankUser;
  temporaryPassword: string;
}

export interface UserPage {
  content: BankUser[];
  totalElements: number;
  last: boolean;
}

export interface UserFilter {
  role?: Role;
  status?: 'BLOCKED';
}

export interface ClientAccount {
  account: {
    accountNumber: string;
    balanceCents: number;
    reservedBalanceCents: number;
    status: 'ACTIVE' | 'BLOCKED' | 'CLOSED';
  };
  cards: CardholderCard[];
}

/** Numéro complet et CVV : renvoyés à l'émission, jamais plus ensuite. */
export interface IssuedCard extends CardholderCard {
  pan: string;
  cvv: string;
}

/** Ce que l'agent doit remettre à la personne : affiché une seule fois. */
export interface Handover {
  name: string;
  phoneNumber: string;
  password?: string;
  card?: IssuedCard;
}
