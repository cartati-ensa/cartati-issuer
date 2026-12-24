package com.cartati.issuer.reconciliation;

import com.cartati.issuer.security.JwtValidator;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/reconciliation")
public class SettlementReconciliationController {

    private final SettlementReconciliationService reconciliationService;
    private final ReconciliationFileRepository fileRepository;
    private final ReconciliationDiscrepancyRepository discrepancyRepository;
    private final JwtValidator jwtValidator;

    public SettlementReconciliationController(
            SettlementReconciliationService reconciliationService,
            ReconciliationFileRepository fileRepository,
            ReconciliationDiscrepancyRepository discrepancyRepository,
            JwtValidator jwtValidator) {
        this.reconciliationService = reconciliationService;
        this.fileRepository = fileRepository;
        this.discrepancyRepository = discrepancyRepository;
        this.jwtValidator = jwtValidator;
    }

    @PostMapping("/files")
    public ResponseEntity<SettlementReportResponse> ingest(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody SettlementManualRequest request) {
        jwtValidator.validateStaff(authorization);
        ReconciliationFile file = reconciliationService.process(
                request.filename(),
                request.csvContent(),
                "MANUAL",
                null);
        return ResponseEntity.ok(report(file));
    }

    @GetMapping("/files/{fileId}")
    public SettlementReportResponse get(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable UUID fileId) {
        jwtValidator.validateStaff(authorization);
        ReconciliationFile file = fileRepository.findByFileId(fileId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Reconciliation file not found"));
        return report(file);
    }

    @GetMapping("/files")
    public Page<SettlementReportResponse> list(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam(required = false) String issuerId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate settlementDate,
            @PageableDefault(size = 20, sort = "processingStartedAt", direction = Sort.Direction.DESC)
            Pageable pageable) {
        jwtValidator.validateStaff(authorization);
        return fileRepository.search(issuerId, settlementDate, pageable)
                .map(file -> report(file));
    }

    private SettlementReportResponse report(ReconciliationFile file) {
        var discrepancies = discrepancyRepository
                .findByFile_IdOrderByLineNumberAscIdAsc(file.getId())
                .stream()
                .map(SettlementDiscrepancyResponse::from)
                .toList();
        return SettlementReportResponse.from(file, discrepancies);
    }
}
