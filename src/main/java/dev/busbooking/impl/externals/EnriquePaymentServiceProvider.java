// Assisted by: Claude Opus 5.5 via Claude Code
package dev.busbooking.impl.externals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletionException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import dev.busbooking.domain.externals.IPaymentServiceProvider;
import dev.busbooking.utils.Promise;

// HTTP client for the Enrique PSP (tools/fake_psp.py serve). Endpoints are documented in tools/README.md.
public class EnriquePaymentServiceProvider implements IPaymentServiceProvider {
	private static final String DEFAULT_BASE_URL = "http://localhost:9090";
	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	private final String baseUrl;
	private final ObjectMapper mapper = new ObjectMapper();
	private final HttpClient http;

	public EnriquePaymentServiceProvider() {
		this(DEFAULT_BASE_URL);
	}

	public EnriquePaymentServiceProvider(String baseUrl) {
		// Paths start with "/", so a trailing slash here would produce "//api/..." and a 404.
		String trimmedBaseUrl = baseUrl;
		while (trimmedBaseUrl.endsWith("/")) {
			trimmedBaseUrl = trimmedBaseUrl.substring(0, trimmedBaseUrl.length() - 1);
		}
		this.baseUrl = trimmedBaseUrl;

		HttpClient.Builder clientBuilder = HttpClient.newBuilder();
		clientBuilder.version(HttpClient.Version.HTTP_1_1);
		clientBuilder.connectTimeout(TIMEOUT);
		this.http = clientBuilder.build();
	}

	// POST /api/intents -> 201 {txnId, paymentUrl}
	// The PSP rejects amountVnd <= 0 with a 400, which rejects this promise.
	@Override
	public Promise<PaymentIntent> createPaymentIntent(long bookingId, String message, long amountVnd, long expiresAtMs) {
		ObjectNode body = this.mapper.createObjectNode();
		body.put("bookingId", bookingId);
		body.put("message", message);
		body.put("amountVnd", amountVnd);
		body.put("expiresAtMs", expiresAtMs);

		Promise<PaymentIntent> result = new Promise<>();
		// Handlers catch their own errors: Promise cannot reject after a throw inside fulfill,
		// and the result would never settle.
		this.post("/api/intents", body, 201).then(responseJson -> {
			PaymentIntent intent;
			try {
				String txnId = this.requireText(responseJson, "txnId");
				String paymentUrl = this.requireText(responseJson, "paymentUrl");
				intent = new PaymentIntent(txnId, paymentUrl);
			} catch (IllegalStateException e) {
				result.reject(e);
				return;
			}
			result.fulfill(intent);
		}).except(result::reject);
		return result;
	}

	// POST /api/refunds -> 200 {txnId}
	// A payment already refunded returns the existing refund txnId, so retries never pay out twice.
	@Override
	public Promise<String> issueRefund(long refundLedgerId, String refundingForTxnId, long amountVnd) {
		ObjectNode body = this.mapper.createObjectNode();
		body.put("refundLedgerId", refundLedgerId);
		body.put("refundingForTxnId", refundingForTxnId);
		body.put("amountVnd", amountVnd);

		Promise<String> result = new Promise<>();
		this.post("/api/refunds", body, 200).then(responseJson -> {
			String refundTxnId;
			try {
				refundTxnId = this.requireText(responseJson, "txnId");
			} catch (IllegalStateException e) {
				result.reject(e);
				return;
			}
			result.fulfill(refundTxnId);
		}).except(result::reject);
		return result;
	}

	// Sends the JSON body and resolves with the parsed response.
	// Rejects on a network error, timeout, unexpected status or invalid JSON.
	private Promise<JsonNode> post(String path, ObjectNode body, int expectedStatus) {
		HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(URI.create(this.baseUrl + path));
		requestBuilder.timeout(TIMEOUT);
		requestBuilder.header("Content-Type", "application/json");
		requestBuilder.POST(HttpRequest.BodyPublishers.ofString(body.toString()));
		HttpRequest request = requestBuilder.build();

		Promise<JsonNode> result = new Promise<>();
		this.http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) -> {
			if (error != null) {
				// sendAsync wraps failures in CompletionException; the cause is the actual error.
				Throwable cause = error;
				if (error instanceof CompletionException && error.getCause() != null) {
					cause = error.getCause();
				}
				result.reject(cause);
				return;
			}
			if (response.statusCode() != expectedStatus) {
				result.reject(new IllegalStateException("PSP " + path + " returned " + response.statusCode() + ": " + response.body()));
				return;
			}
			JsonNode responseJson;
			try {
				responseJson = this.mapper.readTree(response.body());
			} catch (JsonProcessingException e) {
				result.reject(new IllegalStateException("PSP " + path + " returned invalid JSON", e));
				return;
			}
			result.fulfill(responseJson);
		});
		return result;
	}

	// Reads a string field from a PSP response; a missing or non-string field is an error.
	private String requireText(JsonNode json, String fieldName) {
		JsonNode value = json.path(fieldName);
		if (!value.isTextual()) {
			throw new IllegalStateException("PSP response is missing " + fieldName + ": " + json);
		}
		return value.asText();
	}
}
