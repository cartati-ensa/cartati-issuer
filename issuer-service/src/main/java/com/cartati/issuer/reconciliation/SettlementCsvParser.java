package com.cartati.issuer.reconciliation;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class SettlementCsvParser {

    public static final String FORMAT_VERSION = "1.0";

    public ParsedSettlementFile parse(String csvContent) {
        if (csvContent == null || csvContent.isEmpty()) {
            throw new SettlementValidationException("Le fichier CSV est vide");
        }
        if (csvContent.indexOf('\r') >= 0) {
            throw new SettlementValidationException("Les fins de ligne doivent etre LF");
        }
        if (csvContent.indexOf('"') >= 0) {
            throw new SettlementValidationException("Les guillemets ne sont pas autorises");
        }

        String[] rawLines = csvContent.split("\\n", -1);
        List<String[]> lines = new ArrayList<>();
        for (int index = 0; index < rawLines.length; index++) {
            if (index == rawLines.length - 1 && rawLines[index].isEmpty()) {
                continue;
            }
            if (rawLines[index].isEmpty()) {
                throw new SettlementValidationException("Une ligne vide est interdite");
            }
            lines.add(rawLines[index].split(";", -1));
        }
        if (lines.size() < 2) {
            throw new SettlementValidationException("Le fichier doit contenir une ligne H et une ligne T");
        }

        String[] header = lines.get(0);
        if (header.length != 6 || !"H".equals(header[0])) {
            throw new SettlementValidationException("Ligne H invalide ou positionnee incorrectement");
        }
        if (!FORMAT_VERSION.equals(header[1])) {
            throw new SettlementValidationException("Version de format invalide");
        }
        String issuerId = required(header[2], "issuerId");
        LocalDate settlementDate = parseDate(header[3], "settlementDate");
        Instant generatedAt = parseUtc(header[4], "generatedAt");
        UUID fileId = parseUuid(header[5], "fileId");

        String[] trailer = lines.get(lines.size() - 1);
        if (trailer.length != 7 || !"T".equals(trailer[0])) {
            throw new SettlementValidationException("Ligne T invalide ou positionnee incorrectement");
        }

        int recordCount = parseNonNegativeInteger(trailer[1], "recordCount");
        int captureCount = parseNonNegativeInteger(trailer[2], "captureCount");
        long captureTotal = parseNonNegativeLong(trailer[3], "captureTotal");
        int refundCount = parseNonNegativeInteger(trailer[4], "refundCount");
        long refundTotal = parseNonNegativeLong(trailer[5], "refundTotal");
        long netTotal = parseSignedLong(trailer[6], "netTotal");

        List<SettlementDetailRecord> details = new ArrayList<>();
        int actualCaptureCount = 0;
        int actualRefundCount = 0;
        long actualCaptureTotal = 0;
        long actualRefundTotal = 0;

        for (int index = 1; index < lines.size() - 1; index++) {
            String[] fields = lines.get(index);
            if (fields.length != 15 || !"D".equals(fields[0])) {
                throw new SettlementValidationException("Ligne D invalide a la position " + index);
            }

            int lineNumber = parsePositiveInteger(fields[1], "lineNumber");
            if (lineNumber != index) {
                throw new SettlementValidationException("lineNumber incorrect : attendu " + index);
            }
            String movementType = required(fields[2], "movementType");
            if (!"CAPTURE".equals(movementType) && !"REFUND".equals(movementType)) {
                throw new SettlementValidationException("movementType invalide");
            }
            UUID transactionId = parseUuid(fields[3], "transactionId");

            UUID refundId = null;
            if ("REFUND".equals(movementType)) {
                refundId = parseUuid(fields[4], "refundId");
            } else if (!fields[4].isEmpty()) {
                throw new SettlementValidationException("refundId doit etre vide pour CAPTURE");
            }

            String authorizationCode = fields[5];
            if (!authorizationCode.isEmpty()
                    && (authorizationCode.length() != 6
                    || !authorizationCode.matches("[A-Za-z0-9]{6}"))) {
                throw new SettlementValidationException("authorizationCode invalide");
            }
            if (!fields[6].matches("[0-9]{6}")) {
                throw new SettlementValidationException("bin invalide");
            }
            required(fields[7], "maskedPan");
            required(fields[8], "merchantId");
            required(fields[9], "terminalId");

            long amount = parsePositiveLong(fields[10], "amount");
            String currency = required(fields[11], "currency");
            validateCurrency(currency);
            String transactionStatus = required(fields[12], "transactionStatus");
            if (!"CAPTUREE".equals(transactionStatus) && !"REMBOURSEE".equals(transactionStatus)) {
                throw new SettlementValidationException("transactionStatus invalide pour un mouvement");
            }
            Instant authorizedAt = parseUtc(fields[13], "authorizedAt");
            Instant movementAt = parseUtc(fields[14], "movementAt");
            if (!LocalDate.ofInstant(movementAt, java.time.ZoneOffset.UTC).equals(settlementDate)) {
                throw new SettlementValidationException("movementAt n'appartient pas a settlementDate");
            }

            SettlementDetailRecord detail = new SettlementDetailRecord(
                    lineNumber,
                    movementType,
                    transactionId,
                    refundId,
                    authorizationCode,
                    fields[6],
                    fields[7],
                    fields[8],
                    fields[9],
                    amount,
                    currency,
                    transactionStatus,
                    authorizedAt,
                    movementAt);
            details.add(detail);

            if ("CAPTURE".equals(movementType)) {
                actualCaptureCount++;
                actualCaptureTotal = Math.addExact(actualCaptureTotal, amount);
            } else {
                actualRefundCount++;
                actualRefundTotal = Math.addExact(actualRefundTotal, amount);
            }
        }

        if (recordCount != details.size()) {
            throw new SettlementValidationException("recordCount ne correspond pas aux lignes D");
        }
        if (captureCount != actualCaptureCount
                || refundCount != actualRefundCount
                || captureTotal != actualCaptureTotal
                || refundTotal != actualRefundTotal
                || netTotal != actualCaptureTotal - actualRefundTotal) {
            throw new SettlementValidationException("Les totaux ou compteurs du trailer sont incorrects");
        }

        return new ParsedSettlementFile(
                issuerId,
                settlementDate,
                generatedAt,
                fileId,
                details,
                recordCount,
                captureCount,
                captureTotal,
                refundCount,
                refundTotal,
                netTotal);
    }

    private static String required(String value, String field) {
        if (value == null || value.isEmpty()) {
            throw new SettlementValidationException(field + " est obligatoire");
        }
        return value;
    }

    private static LocalDate parseDate(String value, String field) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException exception) {
            throw new SettlementValidationException(field + " invalide");
        }
    }

    private static Instant parseUtc(String value, String field) {
        if (value == null || !value.endsWith("Z")) {
            throw new SettlementValidationException(field + " doit etre ISO-8601 UTC");
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException exception) {
            throw new SettlementValidationException(field + " invalide");
        }
    }

    private static UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(required(value, field));
        } catch (IllegalArgumentException exception) {
            throw new SettlementValidationException(field + " invalide");
        }
    }

    private static void validateCurrency(String currency) {
        if (!currency.matches("[A-Z]{3}")) {
            throw new SettlementValidationException("currency invalide");
        }
        try {
            Currency.getInstance(currency);
        } catch (IllegalArgumentException exception) {
            throw new SettlementValidationException("currency invalide");
        }
    }

    private static int parsePositiveInteger(String value, String field) {
        int parsed = parseInteger(value, field);
        if (parsed <= 0) {
            throw new SettlementValidationException(field + " doit etre positif");
        }
        return parsed;
    }

    private static int parseNonNegativeInteger(String value, String field) {
        int parsed = parseInteger(value, field);
        if (parsed < 0) {
            throw new SettlementValidationException(field + " doit etre positif ou nul");
        }
        return parsed;
    }

    private static int parseInteger(String value, String field) {
        if (value == null || !value.matches("[0-9]+")) {
            throw new SettlementValidationException(field + " invalide");
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new SettlementValidationException(field + " invalide");
        }
    }

    private static long parsePositiveLong(String value, String field) {
        long parsed = parseUnsignedLong(value, field);
        if (parsed <= 0) {
            throw new SettlementValidationException(field + " doit etre positif");
        }
        return parsed;
    }

    private static long parseNonNegativeLong(String value, String field) {
        return parseUnsignedLong(value, field);
    }

    private static long parseUnsignedLong(String value, String field) {
        if (value == null || !value.matches("[0-9]+")) {
            throw new SettlementValidationException(field + " invalide");
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw new SettlementValidationException(field + " invalide");
        }
    }

    private static long parseSignedLong(String value, String field) {
        if (value == null || !value.matches("-?[0-9]+")) {
            throw new SettlementValidationException(field + " invalide");
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw new SettlementValidationException(field + " invalide");
        }
    }
}
