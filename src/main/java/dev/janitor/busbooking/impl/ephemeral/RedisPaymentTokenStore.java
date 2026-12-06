package dev.janitor.busbooking.impl.ephemeral;

import java.time.Duration;
import java.util.Optional;

import dev.janitor.busbooking.impl.toolkit.RedisDict;
import dev.janitor.busbooking.repository.IPaymentTokenStore;
import redis.clients.jedis.RedisClient;

public class RedisPaymentTokenStore implements IPaymentTokenStore {
	private static final String TOKEN_PREFIX = "janitor:payment:token";
	
	private final RedisDict<Long> bookingIdsByToken;
	
	public RedisPaymentTokenStore(RedisClient redisClient) {
		this.bookingIdsByToken = new RedisDict<>(redisClient, TOKEN_PREFIX, Long.class);
	}
	
	@Override
	public void put(String paymentToken, long bookingId, long ttlMs) {
		bookingIdsByToken.put(paymentToken, bookingId, Duration.ofMillis(ttlMs));
	}
	
	@Override
	public Optional<Long> getBookingId(String paymentToken) {
		Long bookingId = bookingIdsByToken.get(paymentToken);
		return bookingId == null ? Optional.empty() : Optional.of(bookingId);
	}
	
	@Override
	public void delete(String paymentToken) {
		bookingIdsByToken.remove(paymentToken);
	}
}
