package com.cartati.issuer.authorization;

public enum AuthorizationOutcome {
    PROCESSING,
    /** CFL-48 : fonds réservés, en attente de validation OTP (statut métier EN_ATTENTE). */
    PENDING_OTP,
    AUTHORIZED,
    REFUSED
}
