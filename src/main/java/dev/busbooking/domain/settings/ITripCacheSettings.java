package dev.busbooking.domain.settings;

// what the trip cache needs from the config, the composition root implements it
public interface ITripCacheSettings {
	int getTripCacheLeaseTtlMs();
	int getTripCacheWaitTimeoutMs();
	int getTripCacheWaitPollMs();
	int getTripCacheTtlSeconds();
	int getTripCacheFlushWindowMs();
	int getTripCacheFlushBatchSize();
	int getTripCachePremiumSpinMs();
	boolean isSearchIdCacheEnabled();
}
