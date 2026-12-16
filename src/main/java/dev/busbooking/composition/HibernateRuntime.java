package dev.busbooking.composition;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.PersistenceUnitTransactionType;
import lombok.Getter;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import dev.busbooking.impl.entities.durable.BookingEntity;
import dev.busbooking.impl.entities.durable.LocationEntity;
import dev.busbooking.impl.entities.durable.OperatorEntity;
import dev.busbooking.impl.entities.durable.PaymentLedgerEntity;
import dev.busbooking.impl.entities.durable.RouteEntity;
import dev.busbooking.impl.entities.durable.TripEntity;
import dev.busbooking.impl.entities.durable.UserEntity;
import dev.busbooking.impl.entities.durable.VehicleEntity;
import dev.busbooking.impl.repos.durable.JPABookingRepository;

import org.flywaydb.core.Flyway;
import org.hibernate.cfg.JdbcSettings;
import org.hibernate.jpa.HibernatePersistenceConfiguration;

/**
 * (C) 2026 gkvndev, All rights reserved.
 * Originally from Patchouli Engine (dev.gkvn.patchouli), the author's personal project.
 * Do not use, copy or redistribute outside of this project without permission.
 */
public final class HibernateRuntime implements AutoCloseable {
	// every @Entity goes here
	private static final Class<?>[] MANAGED_ENTITIES = {
		LocationEntity.class,
		OperatorEntity.class,
		VehicleEntity.class,
		RouteEntity.class,
		TripEntity.class,
		BookingEntity.class,
		PaymentLedgerEntity.class,
		UserEntity.class
	};
	
	@Getter private final EntityManagerFactory entityManagerFactory;
	private final HikariDataSource dataSource;
	
	public HibernateRuntime() {
		ApplicationConfig config = ApplicationConfig.get();
		validateConfig(config);
		this.dataSource = new HikariDataSource(createPoolConfig(config));
		EntityManagerFactory entityManagerFactory = null;
		try {
			// flyway only runs under validate, dont do that in other modes, it'd blow up
			if (config.getDatabaseSchemaMode().equals("validate")) {
				migrateSchema(this.dataSource);
			}
			entityManagerFactory = new HibernatePersistenceConfiguration(config.getDatabaseName())
				.transactionType(PersistenceUnitTransactionType.RESOURCE_LOCAL)
				.managedClasses(MANAGED_ENTITIES)
				.property(JdbcSettings.JAKARTA_NON_JTA_DATASOURCE, this.dataSource)
				.property("hibernate.hbm2ddl.auto", config.getDatabaseSchemaMode())
				.showSql(
					config.isVerboseMode(),
					config.isVerboseMode(),
					config.isVerboseMode()
				)
			.createEntityManagerFactory();
			ensurePostgresExtensions(entityManagerFactory, config.isDatabaseInstallExtensions());
			// only install partial indexes if hibernate is the one doing the db crap
			// otherwise the migration does its job, go figure
			if (config.getDatabaseSchemaMode().equals("update")) {
				ensurePartialIndexes(entityManagerFactory);
			}
		} catch (RuntimeException e) {
			if (entityManagerFactory != null) {
				entityManagerFactory.close();
			}
			this.dataSource.close();
			throw e;
		}
		this.entityManagerFactory = entityManagerFactory;
	}
	
	// the location/operator/vehicle searches call unaccent() in SQL
	private static void ensurePostgresExtensions(
		EntityManagerFactory entityManagerFactory,
		boolean installExtensions
	) {
		try (EntityManager entityManager = entityManagerFactory.createEntityManager()) {
			if (!installExtensions) {
				if (!Boolean.TRUE.equals(entityManager.createNativeQuery(
					"SELECT EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'unaccent')"
				).getSingleResult())) {
					throw new IllegalStateException(
						"PostgreSQL extension unaccent is not installed"
					);
				}
				return;
			}
			EntityTransaction transaction = entityManager.getTransaction();
			try {
				transaction.begin();
				entityManager.createNativeQuery("CREATE EXTENSION IF NOT EXISTS unaccent").executeUpdate();
				transaction.commit();
			} catch (RuntimeException e) {
				if (transaction.isActive()) {
					transaction.rollback();
				}
				throw e;
			}
		}
	}
	
	// flyway owns the schema (phase 1 V1..V16, then phase 2 from V17), hibernate only validates it after
	private static void migrateSchema(HikariDataSource dataSource) {
		Flyway flyway = Flyway.configure()
			.dataSource(dataSource)
			.locations("classpath:db/migration")
			.load();
		flyway.migrate();
	}
	
	// hibernate annotations cannot declare a partial index, so these are made by hand
	private static void ensurePartialIndexes(EntityManagerFactory entityManagerFactory) {
		try (EntityManager entityManager = entityManagerFactory.createEntityManager()) {
			EntityTransaction transaction = entityManager.getTransaction();
			try {
				transaction.begin();
				entityManager.createNativeQuery(JPABookingRepository.ONE_HOLD_PER_USER_DDL).executeUpdate();
				transaction.commit();
			} catch (RuntimeException e) {
				if (transaction.isActive()) {
					transaction.rollback();
				}
				throw e;
			}
		}
	}
	
	private static HikariConfig createPoolConfig(ApplicationConfig config) {
		HikariConfig pool = new HikariConfig();
		pool.setJdbcUrl(config.getDatabaseUrl());
		pool.setUsername(config.getDatabaseUsername());
		pool.setPassword(config.getDatabasePassword());
		pool.setMinimumIdle(config.getDatabasePoolMinimumIdle());
		pool.setMaximumPoolSize(config.getDatabasePoolMaximumSize());
		pool.setConnectionTimeout(config.getDatabaseConnectionTimeoutMs());
		pool.setValidationTimeout(config.getDatabaseValidationTimeoutMs());
		pool.setIdleTimeout(config.getDatabaseIdleTimeoutMs());
		pool.setMaxLifetime(config.getDatabaseMaxLifetimeMs());
		pool.setInitializationFailTimeout(config.getDatabaseConnectionTimeoutMs());
		pool.setPoolName(config.getDatabaseName());
		return pool;
	}
	
	private static void validateConfig(ApplicationConfig config) {
		if (config.getDatabasePoolMinimumIdle() < 0) {
			throw new IllegalArgumentException("DATABASE_POOL_MINIMUM_IDLE cannot be negative");
		}
		if (config.getDatabasePoolMaximumSize() < 1) {
			throw new IllegalArgumentException("DATABASE_POOL_MAXIMUM_SIZE must be positive");
		}
		if (config.getDatabasePoolMinimumIdle() > config.getDatabasePoolMaximumSize()) {
			throw new IllegalArgumentException("DATABASE_POOL_MINIMUM_IDLE cannot exceed DATABASE_POOL_MAXIMUM_SIZE");
		}
		if (config.getDatabaseConnectionTimeoutMs() < 250) {
			throw new IllegalArgumentException("DATABASE_CONNECTION_TIMEOUT_MS must be at least 250");
		}
		if (config.getDatabaseValidationTimeoutMs() < 250) {
			throw new IllegalArgumentException("DATABASE_VALIDATION_TIMEOUT_MS must be at least 250");
		}
		switch (config.getDatabaseSchemaMode()) {
			case "none", "validate", "update", "create", "create-drop" -> {}
			default -> throw new IllegalArgumentException(
				"DATABASE_SCHEMA_MODE must be none, validate, update, create, or create-drop"
			);
		}
	}
	
	@Override
	public void close() {
		if (entityManagerFactory.isOpen()) {
			entityManagerFactory.close();
		}
		if (!dataSource.isClosed()) {
			dataSource.close();
		}
	}
}
