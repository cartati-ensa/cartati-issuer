package com.cartati.issuer.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class SettlementCsvParserTest {

    private final SettlementCsvParser parser = new SettlementCsvParser();

    @Test
    void parsesEmptyValidFile() {
        UUID fileId = UUID.randomUUID();
        String csv = header(fileId, "2026-12-14")
                + "T;0;0;0;0;0;0\n";

        ParsedSettlementFile parsed = parser.parse(csv);

        assertThat(parsed.details()).isEmpty();
        assertThat(parsed.recordCount()).isZero();
        assertThat(parsed.captureTotal()).isZero();
        assertThat(parsed.refundTotal()).isZero();
    }

    @Test
    void parsesCaptureAndRefundDetails() {
        UUID fileId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        UUID refundId = UUID.randomUUID();
        String csv = header(fileId, "2026-12-14")
                + "D;1;CAPTURE;" + transactionId + ";;A1B2C3;497010;497010******7890;M-0001;WEB-01;12550;MAD;CAPTUREE;2026-12-14T10:15:31Z;2026-12-14T18:02:10Z\n"
                + "D;2;REFUND;" + transactionId + ";" + refundId + ";A1B2C3;497010;497010******7890;M-0001;WEB-01;5000;MAD;REMBOURSEE;2026-12-14T10:15:31Z;2026-12-14T19:02:10Z\n"
                + "T;2;1;12550;1;5000;7550\n";

        ParsedSettlementFile parsed = parser.parse(csv);

        assertThat(parsed.details()).hasSize(2);
        assertThat(parsed.details().get(0).movementType()).isEqualTo("CAPTURE");
        assertThat(parsed.details().get(1).refundId()).isEqualTo(refundId);
    }

    @Test
    void rejectsWrongHeaderAndTrailer() {
        String csv = "H;9.9;issuer-service;2026-12-14T;invalid;not-a-uuid\n"
                + "T;0;0;0;0;0;0\n";

        assertThatThrownBy(() -> parser.parse(csv))
                .isInstanceOf(SettlementValidationException.class);
    }

    @Test
    void rejectsIncorrectRecordCountAndTotals() {
        UUID fileId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        String csv = header(fileId, "2026-12-14")
                + "D;1;CAPTURE;" + transactionId + ";;A1B2C3;497010;497010******7890;M-0001;WEB-01;12550;MAD;CAPTUREE;2026-12-14T10:15:31Z;2026-12-14T18:02:10Z\n"
                + "T;2;1;12550;0;0;12550\n";

        assertThatThrownBy(() -> parser.parse(csv))
                .isInstanceOf(SettlementValidationException.class)
                .hasMessageContaining("recordCount");
    }

    @Test
    void rejectsWrongLineNumberAndCrLf() {
        UUID fileId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        String csv = header(fileId, "2026-12-14")
                + "D;2;CAPTURE;" + transactionId + ";;A1B2C3;497010;497010******7890;M-0001;WEB-01;12550;MAD;CAPTUREE;2026-12-14T10:15:31Z;2026-12-14T18:02:10Z\n"
                + "T;1;1;12550;0;0;12550\n";

        assertThatThrownBy(() -> parser.parse(csv))
                .isInstanceOf(SettlementValidationException.class)
                .hasMessageContaining("lineNumber");

        assertThatThrownBy(() -> parser.parse(csv.replace("\n", "\r\n")))
                .isInstanceOf(SettlementValidationException.class)
                .hasMessageContaining("LF");
    }

    private static String header(UUID fileId, String settlementDate) {
        return "H;1.0;issuer-service;" + settlementDate
                + ";2026-12-15T00:05:00Z;" + fileId + "\n";
    }
}
