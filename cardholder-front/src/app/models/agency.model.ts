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

/** Format de page du socle (Spring, VIA_DTO) : les totaux sont dans `page`. */
export interface UserPage {
  content: BankUser[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
}

export type FaultMode = 'BANQUE_LENTE' | 'BANQUE_INDISPONIBLE' | 'REPONSE_PERDUE' | 'MESSAGE_DUPLIQUE';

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

export function passwordHandover({ user, temporaryPassword }: CreatedUser): Handover {
  return {
    name: `${user.firstName} ${user.lastName}`,
    phoneNumber: user.phoneNumber,
    password: temporaryPassword,
    place: user.role === 'MERCHANT' ? 'l’espace commerçant de la boutique' : 'Atlas Banque'
  };
}

/** Ce que l'agent doit remettre à la personne : affiché une seule fois. */
export interface Handover {
  name: string;
  phoneNumber: string;
  password?: string;
  /** Où utiliser ce mot de passe : un commerçant ne se connecte pas à la banque. */
  place?: string;
  card?: IssuedCard;
}

/** CFL-62 : un mouvement que le switch et la banque n'ont pas noté pareil. Montants en centimes. */
export interface Discrepancy {
  transactionId: string;
  refundId: string | null;
  movementType: 'CAPTURE' | 'REFUND';
  discrepancyType: 'MISSING_AT_ISSUER' | 'MISSING_IN_FILE' | 'AMOUNT_MISMATCH' | 'STATUS_MISMATCH';
  expectedAmount: number | null;
  receivedAmount: number | null;
  expectedStatus: string | null;
  receivedStatus: string | null;
}

/** Résultat de la comparaison pour un fichier de compensation (un par nuit, plus les corrections). */
export interface SettlementReport {
  fileId: string | null;
  filename: string;
  issuerId: string;
  settlementDate: string;
  sequenceNumber: number;
  validationStatus: 'VALID' | 'FAILED_VALIDATION';
  validationError: string | null;
  matchingCount: number | null;
  discrepancyCount: number | null;
  captureCount: number | null;
  captureTotal: number | null;
  refundCount: number | null;
  refundTotal: number | null;
  latestValid: boolean;
  discrepancies: Discrepancy[];
}
