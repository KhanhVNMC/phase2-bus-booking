-- Assisted by: Claude Opus 5.5 via Claude Code
--
-- Copies every Phase 1 row (moved to schema phase1 by V17) into the Phase 2 tables, then drops Phase 1.
--
-- IDs:    Phase 1 identity values are kept. Snowflake IDs (epoch 2026) are far larger, so they cannot collide.
-- Time:   Phase 2 stores epoch milliseconds. Phase 1 TIMESTAMP columns written by Hibernate hold UTC
--         (hibernate.jdbc.time_zone=UTC); trips.created_at was filled by a column DEFAULT under the
--         session time zone Asia/Ho_Chi_Minh. users used TIMESTAMPTZ and converts exactly.
-- Money:  Phase 1 NUMERIC(12,2) VND is rounded to Phase 2 BIGINT VND.

INSERT INTO users (
    user_id, full_name, email, password_hash, phone,
    role, status, email_verified, created_at, updated_at
)
SELECT
    u.id, u.full_name, u.email, u.password, u.phone,
    r.name, u.status, u.email_verified,
    floor(extract(epoch FROM u.created_at) * 1000)::bigint,
    floor(extract(epoch FROM u.updated_at) * 1000)::bigint
FROM phase1.users u
JOIN phase1.roles r ON r.id = u.role_id;

INSERT INTO locations (location_id, name, province, address)
SELECT l.id, l.name, l.province, l.address
FROM phase1.locations l;

INSERT INTO operators (operator_id, name, address, phone, email, status, created_at)
SELECT
    o.id, o.name, o.address, o.phone, o.email, o.status,
    floor(extract(epoch FROM o.created_at AT TIME ZONE 'UTC') * 1000)::bigint
FROM phase1.bus_operators o;

-- Phase 1 had no seat layouts. Empty seat_labels means the vehicle supports open seating only.
INSERT INTO vehicles (
    vehicle_id, operator_id, license_plate, vehicle_type,
    seat_capacity, seat_labels, status, created_at
)
SELECT
    v.id, v.operator_id, v.license_plate, v.vehicle_type,
    v.seat_capacity, '{}', v.status,
    floor(extract(epoch FROM v.created_at AT TIME ZONE 'UTC') * 1000)::bigint
FROM phase1.vehicles v;

INSERT INTO routes (route_id, origin_id, destination_id, estimated_duration_minutes, status)
SELECT r.id, r.origin_id, r.destination_id, r.estimated_duration_minutes, r.status
FROM phase1.routes r;

-- Every Phase 1 trip becomes OPEN_SEATING. Phase 1 subtracted confirmed quantities from available_seats,
-- so open_seating_booked = sum of CONFIRMED quantities and total_seats = available_seats + that sum.
-- Cancelling a migrated booking subtracts its count from open_seating_booked, so the two must match.
-- Phase 1 had no booking cutoff; a cutoff of 0 preserves that behaviour for migrated trips.
INSERT INTO trips (
    trip_id, route_id, vehicle_id, departure_time, arrival_time, price,
    seats_type, status, created_at, booking_cutoff_minutes,
    total_seats, assigned_seat_names, open_seating_booked,
    assigned_seating_booked_lo, assigned_seating_booked_hi
)
SELECT
    t.id, t.route_id, t.vehicle_id,
    floor(extract(epoch FROM t.departure_time AT TIME ZONE 'UTC') * 1000)::bigint,
    floor(extract(epoch FROM t.arrival_time AT TIME ZONE 'UTC') * 1000)::bigint,
    round(t.price)::bigint,
    'OPEN_SEATING', t.status,
    floor(extract(epoch FROM t.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh') * 1000)::bigint,
    0,
    t.available_seats + coalesce(booked.seat_count, 0), '{}', coalesce(booked.seat_count, 0),
    0, 0
FROM phase1.trips t
LEFT JOIN (
    SELECT b.trip_id, sum(b.quantity)::integer AS seat_count
    FROM phase1.bookings b
    WHERE b.status = 'CONFIRMED'
    GROUP BY b.trip_id
) booked ON booked.trip_id = t.id;

-- Phase 1 bookings were created CONFIRMED without payment, like the Phase 2 legacy booking endpoint,
-- so no payment_ledger rows are created and cancelling one issues no refund.
-- Phase 1 did not record cancellation time; booked_at is used as the closest known value.
INSERT INTO bookings (
    booking_id, booking_code, user_id, trip_id, passenger_name, passenger_phone,
    unit_price, desired_assigned_seats_lo, desired_assigned_seats_hi, desired_open_seats_count,
    total_amount, status, payment_start_time, booked_at, invalidated_at
)
SELECT
    b.id, b.booking_code, b.user_id, b.trip_id, b.passenger_name, b.passenger_phone,
    round(b.unit_price)::bigint, 0, 0, b.quantity,
    round(b.total_amount)::bigint, b.status,
    floor(extract(epoch FROM b.booked_at AT TIME ZONE 'UTC') * 1000)::bigint,
    floor(extract(epoch FROM b.booked_at AT TIME ZONE 'UTC') * 1000)::bigint,
    CASE
        WHEN b.status = 'CANCELLED' THEN floor(extract(epoch FROM b.booked_at AT TIME ZONE 'UTC') * 1000)::bigint
        ELSE 0
    END
FROM phase1.bookings b;

-- email_verifications is not migrated: verification codes are stored in Redis in Phase 2.
-- Users who were still unverified request a new code.
DROP SCHEMA phase1 CASCADE;
DROP FUNCTION set_users_updated_at();
