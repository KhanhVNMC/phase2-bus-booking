-- the exact same shi as in BookingEntity @Table
CREATE INDEX idx_bookings_user_and_booking_id ON bookings (user_id, booking_id DESC);
-- drop the old one
DROP INDEX idx_bookings_user;
