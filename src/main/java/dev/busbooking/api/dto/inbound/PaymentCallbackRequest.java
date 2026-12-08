package dev.busbooking.api.dto.inbound;

import dev.busbooking.domain.consts.PaymentOutcome;

// POST /api/payments/callback: Sent by the gateway once the charge settles
// the raw body is signed: X-Gateway-Signature = base64(HMAC-SHA256(gateway secret, body)), anything else is a 401.
public record PaymentCallbackRequest(
    String txnId, // the PSP's transaction ref, from the payment intent
    PaymentOutcome outcome // APPROVED | DECLINED | TIMED_OUT
) {}
