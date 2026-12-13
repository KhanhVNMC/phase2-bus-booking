-- Assisted by: Claude Opus 5.5 via Claude Code
--
-- Creates the Phase 2 schema. V18 then copies the Phase 1 data into it and drops Phase 1.
-- Table definitions match the DDL Hibernate generates for the Phase 2 entities,
-- so the application's schema validation passes on startup.

-- Required by the location, operator and vehicle searches.
CREATE EXTENSION IF NOT EXISTS unaccent;

-- Phase 1 tables and their primary key constraints (users_pkey, ...) use the same names as Phase 2.
-- Move them into a separate schema; constraints, indexes and identity sequences move with each table.
CREATE SCHEMA phase1;
ALTER TABLE email_verifications SET SCHEMA phase1;
ALTER TABLE bookings SET SCHEMA phase1;
ALTER TABLE trips SET SCHEMA phase1;
ALTER TABLE routes SET SCHEMA phase1;
ALTER TABLE vehicles SET SCHEMA phase1;
ALTER TABLE locations SET SCHEMA phase1;
ALTER TABLE bus_operators SET SCHEMA phase1;
ALTER TABLE users SET SCHEMA phase1;
ALTER TABLE roles SET SCHEMA phase1;

CREATE TABLE users (
    user_id bigint NOT NULL,
    full_name varchar(255) NOT NULL,
    email varchar(255) NOT NULL,
    password_hash varchar(255) NOT NULL,
    phone varchar(255) NOT NULL,
    role varchar(255) NOT NULL,
    status varchar(255) NOT NULL,
    email_verified boolean NOT NULL,
    created_at bigint NOT NULL,
    updated_at bigint NOT NULL,
    CONSTRAINT users_pkey PRIMARY KEY (user_id),
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT users_role_check CHECK (role IN ('USER', 'ADMIN', 'SUPER_ADMIN')),
    CONSTRAINT users_status_check CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE TABLE locations (
    location_id bigint NOT NULL,
    name varchar(255) NOT NULL,
    province varchar(255) NOT NULL,
    address varchar(255) NOT NULL,
    CONSTRAINT locations_pkey PRIMARY KEY (location_id)
);

CREATE TABLE operators (
    operator_id bigint NOT NULL,
    name varchar(255) NOT NULL,
    address varchar(255) NOT NULL,
    phone varchar(255) NOT NULL,
    email varchar(255) NOT NULL,
    status varchar(255) NOT NULL,
    created_at bigint NOT NULL,
    CONSTRAINT operators_pkey PRIMARY KEY (operator_id),
    CONSTRAINT operators_status_check CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE TABLE vehicles (
    vehicle_id bigint NOT NULL,
    operator_id bigint NOT NULL,
    license_plate varchar(255) NOT NULL,
    vehicle_type varchar(255) NOT NULL,
    seat_capacity integer NOT NULL,
    seat_labels varchar(255)[] NOT NULL,
    status varchar(255) NOT NULL,
    created_at bigint NOT NULL,
    CONSTRAINT vehicles_pkey PRIMARY KEY (vehicle_id),
    CONSTRAINT uq_vehicles_license_plate UNIQUE (license_plate),
    CONSTRAINT vehicles_status_check CHECK (status IN ('ACTIVE', 'INACTIVE', 'MAINTENANCE'))
);
CREATE INDEX idx_vehicles_operator ON vehicles (operator_id);

CREATE TABLE routes (
    route_id bigint NOT NULL,
    origin_id bigint NOT NULL,
    destination_id bigint NOT NULL,
    estimated_duration_minutes integer NOT NULL,
    status varchar(255) NOT NULL,
    CONSTRAINT routes_pkey PRIMARY KEY (route_id),
    CONSTRAINT routes_status_check CHECK (status IN ('ACTIVE', 'INACTIVE'))
);
CREATE INDEX idx_routes_endpoints ON routes (origin_id, destination_id);

CREATE TABLE trips (
    trip_id bigint NOT NULL,
    route_id bigint NOT NULL,
    vehicle_id bigint NOT NULL,
    departure_time bigint NOT NULL,
    arrival_time bigint NOT NULL,
    price bigint NOT NULL,
    seats_type varchar(255) NOT NULL,
    status varchar(255) NOT NULL,
    created_at bigint NOT NULL,
    booking_cutoff_minutes integer NOT NULL,
    total_seats integer NOT NULL,
    assigned_seat_names varchar(255)[] NOT NULL,
    open_seating_booked integer NOT NULL,
    assigned_seating_booked_lo bigint NOT NULL,
    assigned_seating_booked_hi bigint NOT NULL,
    CONSTRAINT trips_pkey PRIMARY KEY (trip_id),
    CONSTRAINT trips_seats_type_check CHECK (seats_type IN ('OPEN_SEATING', 'ASSIGNED_SEATING')),
    CONSTRAINT trips_status_check CHECK (status IN ('SCHEDULED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'))
);
CREATE INDEX idx_trips_route_departure ON trips (route_id, departure_time);
CREATE INDEX idx_trips_departure ON trips (departure_time);

CREATE TABLE bookings (
    booking_id bigint NOT NULL,
    booking_code varchar(255) NOT NULL,
    user_id bigint NOT NULL,
    trip_id bigint NOT NULL,
    passenger_name varchar(255) NOT NULL,
    passenger_phone varchar(255) NOT NULL,
    unit_price bigint NOT NULL,
    desired_assigned_seats_lo bigint NOT NULL,
    desired_assigned_seats_hi bigint NOT NULL,
    desired_open_seats_count integer NOT NULL,
    total_amount bigint NOT NULL,
    status varchar(255) NOT NULL,
    payment_start_time bigint NOT NULL,
    booked_at bigint NOT NULL,
    invalidated_at bigint NOT NULL,
    CONSTRAINT bookings_pkey PRIMARY KEY (booking_id),
    CONSTRAINT uq_bookings_booking_code UNIQUE (booking_code),
    CONSTRAINT bookings_status_check CHECK (
        status IN ('PAYMENT_HOLDING', 'CONFIRMED', 'ABANDONED_PAYMENT', 'CANCELLED')
    )
);
CREATE INDEX idx_bookings_user ON bookings (user_id);
CREATE INDEX idx_bookings_trip ON bookings (trip_id);
-- Used by the expired-hold sweep.
CREATE INDEX idx_bookings_status_payment_start ON bookings (status, payment_start_time);
-- At most one PAYMENT_HOLDING booking per user. A concurrent second insert fails and rolls back its seat claim.
CREATE UNIQUE INDEX uq_bookings_one_hold_per_user ON bookings (user_id) WHERE status = 'PAYMENT_HOLDING';

CREATE TABLE payment_ledger (
    ledger_id bigint NOT NULL,
    booking_id bigint NOT NULL,
    entry_type varchar(255) NOT NULL,
    amount bigint NOT NULL,
    status varchar(255) NOT NULL,
    txn_id varchar(255),
    refunding_for_txn_id varchar(255),
    created_at bigint NOT NULL,
    updated_at bigint NOT NULL,
    CONSTRAINT payment_ledger_pkey PRIMARY KEY (ledger_id),
    CONSTRAINT uq_payment_ledger_txn_id UNIQUE (txn_id),
    CONSTRAINT uq_payment_ledger_refunding_for_txn_id UNIQUE (refunding_for_txn_id),
    CONSTRAINT payment_ledger_entry_type_check CHECK (entry_type IN ('PAYMENT_IN', 'REFUND_OUT')),
    CONSTRAINT payment_ledger_status_check CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED'))
);
CREATE INDEX idx_payment_ledger_booking ON payment_ledger (booking_id);
