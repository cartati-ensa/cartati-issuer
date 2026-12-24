package com.cartati.issuer.reconciliation;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.issuer.security.JwtValidator;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SettlementReconciliationControllerTest {

    private MockMvc mockMvc;
    private JwtValidator jwtValidator;
    private ReconciliationFileRepository fileRepository;
    private SettlementReconciliationController controller;

    @BeforeEach
    void setUp() {
        jwtValidator = org.mockito.Mockito.mock(JwtValidator.class);
        SettlementReconciliationService reconciliationService =
                org.mockito.Mockito.mock(SettlementReconciliationService.class);
        fileRepository = org.mockito.Mockito.mock(ReconciliationFileRepository.class);
        ReconciliationDiscrepancyRepository discrepancyRepository =
                org.mockito.Mockito.mock(ReconciliationDiscrepancyRepository.class);
        controller = new SettlementReconciliationController(
                reconciliationService,
                fileRepository,
                discrepancyRepository,
                jwtValidator);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();
    }

    @Test
    void reconciliationReportRequiresStaffJwt() throws Exception {
        UUID fileId = UUID.randomUUID();
        ReconciliationFile file = new ReconciliationFile(
                fileId,
                "CARTATI_SETTLEMENT_issuer-service_20261214_001.csv",
                "issuer-service",
                LocalDate.parse("2026-12-14"),
                1,
                null,
                Instant.parse("2026-12-15T00:05:00Z"),
                Instant.parse("2026-12-15T00:06:00Z"),
                "MANUAL",
                "VALID",
                "RECONCILED",
                "H;1.0;issuer-service;2026-12-14;2026-12-15T00:05:00Z;" + fileId + "\n"
                        + "T;0;0;0;0;0;0\n");
        when(jwtValidator.validateStaff("Bearer staff")).thenReturn(UUID.randomUUID());
        when(fileRepository.findByFileId(fileId)).thenReturn(java.util.Optional.of(file));

        mockMvc.perform(get("/api/v1/reconciliation/files/" + fileId)
                        .header("Authorization", "Bearer staff"))
                .andExpect(status().isOk());

        verify(jwtValidator).validateStaff("Bearer staff");
    }

    @Test
    void reconciliationListRequiresStaffJwt() throws Exception {
        when(jwtValidator.validateStaff("Bearer staff")).thenReturn(UUID.randomUUID());
        when(fileRepository.search(
                nullable(String.class),
                nullable(java.time.LocalDate.class),
                any()))
                .thenReturn(new PageImpl<>(List.of()));

        controller.list("Bearer staff", null, null,
                org.springframework.data.domain.PageRequest.of(0, 20));

        verify(jwtValidator).validateStaff("Bearer staff");
    }
}
