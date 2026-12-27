export interface CardholderAccount {
  balanceCents: number;
  reservedBalanceCents: number;
  currency: string;
  status: 'ACTIVE' | 'BLOCKED' | 'CLOSED';
}

export interface CardholderCard {
  cardToken: string;
  maskedPan: string;
  expiryMonth: number;
  expiryYear: number;
  status: 'ACTIVE' | 'BLOCKED' | 'EXPIRED' | 'CANCELLED';
  cardType: 'DEBIT' | 'CREDIT' | 'PREPAID';
  dailyLimitCents: number | null;
  monthlyLimitCents: number | null;
  /** Seulement pour une carte prépayée. */
  prepaid?: Prepaid | null;
}

/** CFL-73 : le solde propre d'une carte prépayée. Le plafond limite les recharges, pas les remboursements. */
export interface Prepaid {
  balanceCents: number;
  reservedBalanceCents: number;
  level: 'ANONYMOUS' | 'VERIFIED';
  maxBalanceCents: number;
  accountAvailableCents: number;
}

export interface CardholderOperation {
  transactionId: string;
  status: 'EN_ATTENTE' | 'AUTORISEE' | 'REFUSEE' | 'ANNULEE' | 'CAPTUREE' | 'REMBOURSEE';
  declineCode: string | null;
  authorizationCode: string | null;
  amountCents: number;
  currency: string;
  maskedPan: string | null;
  requestedAt: string;
  respondedAt: string;
  capturedAmountCents: number | null;
  refundedAmountCents: number | null;
}

export interface CardholderOperationPage {
  content: CardholderOperation[];
  number: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

/** Paiement en ligne qui attend le code du client (CFL-48). */
export interface PendingCode {
  transactionId: string;
  amountCents: number;
  currency: string;
  maskedPan: string;
  otp: string;
  otpExpiresAt: string;
}

export interface CardBlockResponse {
  cardToken: string;
  status: 'BLOCKED';
  message: string;
}
