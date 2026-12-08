package dev.busbooking.domain.security;

// this ensures that the webhook body really came from the payment gateway
// otherwise we will go bankrupt in like 2 picoseconds
public interface IWebhookSignatures {
	// false on a missing, malformed or wrong signature, never throws
	boolean verify(byte body[], String signature);
}
