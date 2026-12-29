/** CFL-55 : un code de paiement. Il sert une seule fois, pendant 2 minutes. Aucun numéro de carte ici. */
export interface WalletCode {
  token: string;
  cryptogram: string;
  expiresAt: string;
}

/** Ce que lit le terminal du commerçant (cartati-acquirer/docs/qr-portefeuille.md). */
export const qrText = ({ token, cryptogram }: WalletCode): string => `CARTATI1:${token}:${cryptogram}`;
