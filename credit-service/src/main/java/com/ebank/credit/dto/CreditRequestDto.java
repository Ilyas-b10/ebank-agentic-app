package com.ebank.credit.dto;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record CreditRequestDto(Long id, String reference, Long clientId, BigDecimal amount, int durationMonths,
                               CreditStatus status, String decisionReason, Channel channel,
                               Instant submittedAt, Instant decidedAt) {

    public static CreditRequestDto from(CreditRequest c) {
        return new CreditRequestDto(c.getId(), c.getReference(), c.getClientId(), c.getAmount(),
                c.getDurationMonths(), c.getStatus(), c.getDecisionReason(), c.getChannel(),
                c.getSubmittedAt(), c.getDecidedAt());
    }
}
