package com.cartati.issuer.cardholder;

import java.util.List;

public record CardholderOperationPageResponse(
        List<CardholderOperationResponse> content,
        int number,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last) {
}
