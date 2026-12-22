/**
 * Charge utile d'un QR de paiement mobile — canal MOBILE_WALLET du contrat A→B : un token de carte
 * et son cryptogramme à usage unique (anti-rejeu), jamais le PAN, le CVV, l'OTP ni le JWT.
 *
 * Émise par le service de tokenisation (CFL-45, B — « À faire ») et exposée au porteur par CFL-55
 * (« À faire »). Aucune API d'émission n'est publiée à ce jour : ce modèle décrit la forme attendue
 * pour le composant d'affichage, il n'invente pas de données de paiement.
 */
export interface WalletPaymentCode {
  /** Référence tokenisée de la carte (jamais le PAN). */
  token: string;
  /** Cryptogramme à usage unique lié à ce paiement (anti-rejeu). */
  cryptogram: string;
  /** Devise ISO (ex. « MAD ») — affichage seulement, hors QR. */
  currency?: string;
  /** Fin de validité ISO 8601 UTC — affichage seulement, hors QR. */
  expiresAt?: string;
}
