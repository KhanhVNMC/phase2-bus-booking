package dev.busbooking.composition;

import redis.clients.jedis.CommandObject;
import redis.clients.jedis.ConnectionPoolConfig;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisClientConfig;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.exceptions.JedisConnectionException;
import redis.clients.jedis.executors.CommandExecutor;
import redis.clients.jedis.executors.DefaultCommandExecutor;
import redis.clients.jedis.providers.PooledConnectionProvider;
import redis.clients.jedis.util.JedisURIHelper;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;

/**
 * (C) 2026 gkvndev, All rights reserved.
 * Originally from Patchouli Engine (dev.gkvn.patchouli), the author's personal project.
 * Do not use, copy or redistribute outside of this project without permission.
 */
public final class RedisRuntime implements AutoCloseable {
	private final RedisClient client;
	
	public RedisRuntime(ApplicationConfig config) {
		Objects.requireNonNull(config, "config");
		validateConfig(config);
		URI redisUri = URI.create(config.getRedisUrl().isBlank()
			? "redis://" + config.getRedisHost() + ":" + config.getRedisPort()
			: config.getRedisUrl()
		);
		DefaultJedisClientConfig clientConfig = DefaultJedisClientConfig.builder(redisUri)
			.connectionTimeoutMillis(config.getRedisConnectionTimeoutMs())
			.socketTimeoutMillis(config.getRedisSocketTimeoutMs())
			.clientName("janitor-redis")
		.build();
		ConnectionPoolConfig poolConfig = new ConnectionPoolConfig();
		poolConfig.setTestOnBorrow(false);
		poolConfig.setTestWhileIdle(true);
		poolConfig.setTimeBetweenEvictionRuns(Duration.ofSeconds(5));
		poolConfig.setMinEvictableIdleDuration(Duration.ofSeconds(10));
		poolConfig.setNumTestsPerEvictionRun(-1);
		poolConfig.setMinIdle(config.getRedisPoolMinimumIdle());
		poolConfig.setMaxIdle(config.getRedisPoolMaximumIdle());
		poolConfig.setMaxTotal(config.getRedisPoolMaximumTotal());
		
		this.client = connect(buildTuffClient(
			JedisURIHelper.getHostAndPort(redisUri),
			clientConfig,
			poolConfig
		));
	}
	
	private static RedisClient buildTuffClient(HostAndPort endpoint, JedisClientConfig clientConfig, ConnectionPoolConfig poolConfig) {
		PooledConnectionProvider provider = new PooledConnectionProvider(endpoint, clientConfig, poolConfig);
		CommandExecutor weak = new DefaultCommandExecutor(provider);
		CommandExecutor tuffExecutor = new CommandExecutor() {
			@Override
			public <T> T executeCommand(CommandObject<T> commandObject) {
				JedisConnectionException lastFault = null;
				boolean poolPurgeFailed = false;
				// make the client tuffer against redis errors
				for (int i = 0; i < 3; ++i) {
					if (i > 0) try {
						Thread.sleep(100L * i);
					} catch (InterruptedException irq) {
						Thread.currentThread().interrupt();
						throw new JedisConnectionException("interrrupted during backoff");
					}
					// tolerates SF, DF, throws on TF
					try {
						return weak.executeCommand(commandObject);
					} catch (JedisConnectionException e) {
						try {
							provider.getPool().clear(); // best effort
						} catch (Exception ignored) {
							poolPurgeFailed = true;
						}
						lastFault = e;
					}
				}
				// x86 nightmare in CRUD app, how ironic is that?
				throw new JedisConnectionException("Redis triple faulted (PPF: " + poolPurgeFailed + ")", lastFault);
			}
			@Override
			public void close() throws Exception {
				weak.close();
			}
		};
		return RedisClient.builder()
			.connectionProvider(provider)
			.commandExecutor(tuffExecutor)
		.build();
	}
	
	private static RedisClient connect(RedisClient client) {
		try {
			client.ping();
			return client;
		} catch (Exception e) {
			client.close();
			throw new RuntimeException("Cannot connect to Redis service", e);
		}
	}
	
	private static void validateConfig(ApplicationConfig config) {
		if (config.getRedisConnectionTimeoutMs() < 1) {
			throw new IllegalArgumentException("REDIS_CONNECTION_TIMEOUT_MS must be positive");
		}
		if (config.getRedisSocketTimeoutMs() < 1) {
			throw new IllegalArgumentException("REDIS_SOCKET_TIMEOUT_MS must be positive");
		}
		if (config.getRedisPoolMinimumIdle() < 0) {
			throw new IllegalArgumentException("REDIS_POOL_MINIMUM_IDLE cannot be negative");
		}
		if (config.getRedisPoolMaximumIdle() < 1) {
			throw new IllegalArgumentException("REDIS_POOL_MAXIMUM_IDLE must be positive");
		}
		if (config.getRedisPoolMaximumTotal() < 1) {
			throw new IllegalArgumentException("REDIS_POOL_MAXIMUM_TOTAL must be positive");
		}
		if (config.getRedisPoolMinimumIdle() > config.getRedisPoolMaximumIdle()) {
			throw new IllegalArgumentException("REDIS_POOL_MINIMUM_IDLE cannot exceed REDIS_POOL_MAXIMUM_IDLE");
		}
		if (config.getRedisPoolMaximumIdle() > config.getRedisPoolMaximumTotal()) {
			throw new IllegalArgumentException("REDIS_POOL_MAXIMUM_IDLE cannot exceed REDIS_POOL_MAXIMUM_TOTAL");
		}
	}
	
	public RedisClient client() {
		return client;
	}
	
	@Override
	public void close() {
		client.close();
	}
}
