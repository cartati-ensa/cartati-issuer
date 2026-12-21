package com.cartati.issuer.authorization;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class AuthorizationMdcFilter extends OncePerRequestFilter {

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern CORRELATION_ID_PATTERN = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return !(uri.startsWith("/api/v1/authorizations")
                || uri.startsWith("/api/v1/captures")
                || uri.startsWith("/api/v1/refunds")
                || uri.startsWith("/api/v1/reversals"));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String transactionId = request.getHeader("X-Transaction-Id");
        String correlationId = request.getHeader("X-Correlation-Id");
        boolean transactionIdSet = transactionId != null && UUID_PATTERN.matcher(transactionId).matches();
        boolean correlationIdSet = correlationId != null && CORRELATION_ID_PATTERN.matcher(correlationId).matches();

        try {
            if (transactionIdSet) {
                MDC.put("transactionId", UUID.fromString(transactionId).toString());
            }
            if (correlationIdSet) {
                MDC.put("correlationId", correlationId);
            }
            filterChain.doFilter(request, response);
        } finally {
            if (transactionIdSet) {
                MDC.remove("transactionId");
            }
            if (correlationIdSet) {
                MDC.remove("correlationId");
            }
        }
    }
}
