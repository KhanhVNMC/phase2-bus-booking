package dev.busbooking.impl.services;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.busbooking.domain.settings.IBookingSettings;
import dev.busbooking.domain.Venera;
import dev.busbooking.domain.consts.BookingStatus;
import dev.busbooking.domain.consts.LedgerEntryType;
import dev.busbooking.domain.consts.LedgerStatus;
import dev.busbooking.domain.consts.PaymentOutcome;
import dev.busbooking.domain.consts.ReserveResult;
import dev.busbooking.domain.consts.SeatsType;
import dev.busbooking.domain.consts.ServiceFailure;
import dev.busbooking.domain.consts.TripStatus;
import dev.busbooking.domain.entities.Booking;
import dev.busbooking.domain.entities.PaymentLedgerEntry;
import dev.busbooking.domain.entities.SeatSet;
import dev.busbooking.domain.entities.Trip;
import dev.busbooking.domain.entities.User;
import dev.busbooking.domain.externals.IPaymentServiceProvider;
import dev.busbooking.domain.externals.IPaymentServiceProvider.PaymentIntent;
import dev.busbooking.domain.repos.durable.IBookingRepository;
import dev.busbooking.domain.repos.durable.ITripRepository;
import dev.busbooking.domain.repos.durable.IUserRepository;
import dev.busbooking.domain.services.IBookingService;
import dev.busbooking.utils.QWordPtr;
import dev.busbooking.domain.repos.durable.IPaymentLedgerRepository;
import dev.busbooking.domain.repos.durable.ITransactionExecutor;
import dev.busbooking.domain.services.ServiceException;
import dev.busbooking.utils.Snowflake;
import dev.busbooking.utils.Sputnik;

// a booking is born PAYMENT_HOLDING, then either CONFIRMED (paid) or ABANDONED_PAYMENT (expired, declined, dropped)
// a CONFIRMED one can still become CANCELLED (full refund) before the trip's booking cutoff
// every status change is a guarded UPDATE in the repo, so whoever flips it first wins and the rest see false
public class BookingService implements IBookingService {
	private static final int MAX_PASSENGER_NAME_LENGTH = 100;
	
	private final ITransactionExecutor txExec;
	private final IBookingRepository bookingRepo;
	private final ITripRepository tripRepo;
	private final IUserRepository userRepo;
	private final IPaymentLedgerRepository ledgerRepo;
	private final IPaymentServiceProvider psp;
	private final int maxSeatsPerBooking;
	private final long paymentExpiryMs;
	private final long pspIntentExpiryMs;
	
	public BookingService(
		IBookingSettings settings, ITransactionExecutor txExec, IBookingRepository bookingRepo, ITripRepository tripRepo, IUserRepository userRepo,
		IPaymentLedgerRepository ledgerRepo, IPaymentServiceProvider psp
	) {
		this.txExec = txExec;
		this.bookingRepo = bookingRepo;
		this.tripRepo = tripRepo;
		this.userRepo = userRepo;
		this.ledgerRepo = ledgerRepo;
		this.psp = psp;
		this.maxSeatsPerBooking = settings.getMaxSeatsPerBooking();
		this.paymentExpiryMs = settings.getPaymentHoldTtlSeconds() * 1000L;
		this.pspIntentExpiryMs = settings.getPspIntentTtlSeconds() * 1000L;
	}
	
	@Override
	public PaymentHold hold(long userId, long tripId, String passengerName, String passengerPhone, Integer quantity, List<String> seats) {
		Booking booking = this.reserveHold(userId, tripId, passengerName, passengerPhone, quantity, seats, false);
		long now = System.currentTimeMillis();
		PaymentIntent intent;
		try {
			// ask the PSP that we want to get paid, so buckle up
			intent = this.psp.createPaymentIntent(
				booking.id(), booking.bookingCode(),
				booking.totalAmount(), now + this.pspIntentExpiryMs
			).await();
			// insert the PENDING ledger, wait for webhook to call back
			if (!ledgerRepo.create(PaymentLedgerEntry.payIn(Snowflake.get().nextId(), 
				booking.id(), booking.totalAmount(), intent.txnId(), now
			))) {
				throw new RuntimeException("i wish goto was here");
			}
		} catch (Throwable t) {
			// the intent phucking exploded, release the ticket immediately
			bookingRepo.release(booking.id(), BookingStatus.PAYMENT_HOLDING, BookingStatus.ABANDONED_PAYMENT, System.currentTimeMillis(), null);
			throw ServiceException.failed(ServiceFailure.BUSINESS_ERROR, "Failed to initialize payment");
		}
		return new PaymentHold(booking, intent.paymentUrl());
	}
	
	@Override
	public PaymentHold holdWithoutPayment(long userId, long tripId, String passengerName, String passengerPhone, Integer quantity, List<String> seats) {
		Booking booking = this.reserveHold(userId, tripId, passengerName, passengerPhone, quantity, seats, false);
		return new PaymentHold(booking, null); // nothin to pay
	}
	
	@Deprecated(since = "Phase 2") @Override
	public Booking bookLegacy(long userId, long tripId, String passengerName, String passengerPhone, Integer quantity, List<String> seats) {
		// basically, its phase 1, the phucking thing is born as CONFIRMED, no payment needed
		// unrealistic? ABSOLUTELY, fast to compared to phase 1? definitely
		return this.reserveHold(userId, tripId, passengerName, passengerPhone, quantity, seats, true);
	}
	
	@Override
	public void settlePayment(String txnId, PaymentOutcome outcome) {
		this.txExec.openAtomicTxV(transact -> {
			long now = System.currentTimeMillis();
			LedgerStatus terminalStatus = (outcome == PaymentOutcome.APPROVED) ? LedgerStatus.SUCCEEDED : LedgerStatus.FAILED;
			// for a nonsense (for now) txnId, just blows up so that the PSP knows to send that webhook 
			// again some time later when hopefully that txnId is not nonsense anymore
			PaymentLedgerEntry entry = ledgerRepo.findByTxnId(transact, txnId).orElseThrow(() ->
				ServiceException.failed(ServiceFailure.UNAVAILABLE, "txnId doesn't exist, yet, try again later bud")
			);
			// the psp could call this endpoint all it wants, this is handled
			if (!ledgerRepo.finalizeTransaction(transact, txnId, terminalStatus, now)) {
				return; // already finalized (duplicate webhook)
			}
			// a REFUND_OUT row is ignored, the finalize above already covers it
			// refund out is basically the PSP calling the webhook after refunding succeed
			// the body below this is for PAYMENT_IN (money flowing INTO us), to settle tickets payment accordingly
			if (entry.entryType() == LedgerEntryType.REFUND_OUT) {
				return;
			}
			// inbound money webhook processing
			long bookingId = entry.bookingId();
			if (outcome != PaymentOutcome.APPROVED) {
				// declined or timed out; nothing was paid, the seats go back right away
				bookingRepo.release(transact, bookingId, BookingStatus.PAYMENT_HOLDING, BookingStatus.ABANDONED_PAYMENT, now, null);
				return;
			}
			// true if paid in time & still PAYMENT_HOLDING, yay, got a ticket
			if (bookingRepo.confirm(transact, bookingId, now, this.paymentExpiryMs)) {
				return;
			}
			// late payment: their money moved to US already, so release right away 
			// (dont wait for the sweeper), and refund so they wont sue the shit out of us
			Booking booking = this.requireBooking(bookingId);
			// immediately release and flip to abandoned (without waiting for the gc)
			if (booking.status() == BookingStatus.PAYMENT_HOLDING) {
				bookingRepo.release(transact, bookingId, BookingStatus.PAYMENT_HOLDING, BookingStatus.ABANDONED_PAYMENT, now, null);
			}
			// when it reaches this point, status is always either HOLDING (about to be swept) or ABANDONED (swept)
			// but we already took the customer's money, so refund it
			ledgerRepo.create(transact, PaymentLedgerEntry.refund(
				Snowflake.get().nextId(), bookingId,
				entry.amount(), txnId,
				now
			));
		});
	}
	
	@Override
	public Booking settleWithoutPayment(long bookingId, PaymentOutcome outcome) {
		long now = System.currentTimeMillis();
		if (outcome == PaymentOutcome.APPROVED) {
			bookingRepo.confirm(bookingId, now, this.paymentExpiryMs);
		} else {
			bookingRepo.release(bookingId, BookingStatus.PAYMENT_HOLDING, BookingStatus.ABANDONED_PAYMENT, now, null);
		}
		return this.requireBooking(bookingId);
	}
	
	@Override
	public Booking get(long userId, boolean admin, long bookingId) {
		Booking booking = this.requireBooking(bookingId);
		requireAccess(userId, admin, booking);
		return booking;
	}
	
	@Override
	public List<Booking> history(QWordPtr totalBookings, long userId, Long pageIndex, Long pageSize) {
		return bookingRepo.listByUser(totalBookings, userId, pageIndex, pageSize);
	}

	@Override
	public List<Booking> adminSearch(QWordPtr totalBookings, Long userId, Long tripId, BookingStatus status, Long pageIndex, Long pageSize) {
		return bookingRepo.adminSearch(totalBookings, userId, tripId, status, pageIndex, pageSize);
	}
	
	@Override
	public Booking cancel(long userId, boolean admin, long bookingId) {
		Booking booking = this.requireBooking(bookingId);
		requireAccess(userId, admin, booking);
		long now = System.currentTimeMillis();
		Trip trip = this.requireTrip(booking.tripId());
		requireBeforeCutoff(trip, now);
		
		boolean released;
		if (booking.status() == BookingStatus.PAYMENT_HOLDING) {
			// freed right now, the user can hold again immediately
			released = bookingRepo.release(bookingId, 
				BookingStatus.PAYMENT_HOLDING, BookingStatus.ABANDONED_PAYMENT, 
				now, null
			);
		} else if (booking.status() == BookingStatus.CONFIRMED) {
			released = bookingRepo.release(bookingId, 
				BookingStatus.CONFIRMED, BookingStatus.CANCELLED,
				now, (eman, latestBooking) -> ledgerRepo.queueRefundWithTransact(eman, now, latestBooking)
			);
		} else {
			throw ServiceException.failed(ServiceFailure.BUSINESS_ERROR, "Booking is already " + booking.status());
		}
		if (!released) {
			// paid, expired or cancelled by someone else between our read and the flip
			throw ServiceException.failed(ServiceFailure.BUSINESS_ERROR, "Booking changed meanwhile, it is now " + this.requireBooking(bookingId).status());
		}
		return this.requireBooking(bookingId);
	}
	
	@Override
	public int sweepExpiredHolds() {
		long now = System.currentTimeMillis();
		int abandonedHolds = 0;
		for (Booking expired : bookingRepo.findExpiredHolds(now, this.paymentExpiryMs, -1)) {
			// false = paid or dropped in the meantime, not ours to sweep anymore
			if (bookingRepo.release(expired.id(), BookingStatus.PAYMENT_HOLDING, BookingStatus.ABANDONED_PAYMENT, now, null)) {
				++abandonedHolds;
			}
		}
		return abandonedHolds;
	}
	
	// reserve but not paid yet; all fate on the payment processor
	// legacyOneShot is basically phase 1; no hold and no payment at all, phuck it we ball
	private Booking reserveHold(
		long userId, long tripId, String passengerName, String passengerPhone, Integer quantity, List<String> seats,
		boolean legacyOneShot
	) {
		User user = this.requireUser(userId);
		// no name/phone = booking for yourself
		String name = Sputnik.trimToNull(passengerName);
		if (name == null) {
			name = user.fullName();
		}
		name = Venera.requireText(name, "passengerName", MAX_PASSENGER_NAME_LENGTH);
		String phone = Sputnik.trimToNull(passengerPhone);
		if (phone == null) {
			phone = user.phone();
		}
		phone = Venera.requirePhone(phone, "passengerPhone");
		
		long now = System.currentTimeMillis();
		Trip trip = this.requireTrip(tripId);
		if (trip.status() != TripStatus.SCHEDULED) {
			throw ServiceException.failed(ServiceFailure.BUSINESS_ERROR, "Trip is " + trip.status() + ", not open for booking");
		}
		requireBeforeCutoff(trip, now);
		
		SeatSet desiredSeats = SeatSet.EMPTY;
		int desiredOpenSeats = 0;
		int seatCount;
		// for assigned set, convert a firendly list into a bitset128
		if (trip.seatsType() == SeatsType.ASSIGNED_SEATING) {
			desiredSeats = this.toSeatSet(trip, seats);
			seatCount = desiredSeats.popcnt();
		} else {
			desiredOpenSeats = Venera.requireRange(quantity, "quantity", 1, this.maxSeatsPerBooking);
			seatCount = desiredOpenSeats;
		}
		Booking booking = new Booking(Snowflake.get().nextId(),
			"BK-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20),
			userId, tripId,
			name, phone,
			trip.price(),
			desiredSeats, desiredOpenSeats,
			trip.price() * seatCount,
			legacyOneShot ? BookingStatus.CONFIRMED : BookingStatus.PAYMENT_HOLDING, // legacy borns confirmed
			now, 
			legacyOneShot ? now : 0, // a hold is not booked yet
			0 // not invalidated yet
		);
		ReserveResult result = bookingRepo.reserve(booking, trip.seatsType());
		if (result == ReserveResult.ALREADY_HOLDING) {
			// prevent bot users from hoarding all the tickets, the user is already waiting on payment
			// dont let them buy more
			throw ServiceException.conflict("You already have a booking waiting for payment, pay or cancel it first");
		}
		if (result == ReserveResult.SEATS_UNAVAILABLE) {
			if (trip.seatsType() == SeatsType.ASSIGNED_SEATING) {
				throw ServiceException.conflict("Some of these seats are already taken");
			}
			throw ServiceException.failed(ServiceFailure.INSUFFICIENT_SEATS, "Not enough seats left");
		}
		return booking;
	}
	
	// names -> bits of the trip's seat map. trimmed, case insensitive, every name must exist, no repeats
	// the names are whatever the operator called them ("TH-36", "ND-18"), so no pattern checks, only the map
	private SeatSet toSeatSet(Trip trip, List<String> desiredSeats) {
		if (desiredSeats == null || desiredSeats.isEmpty()) {
			throw ServiceException.invalid("seats is required for this trip");
		}
		if (desiredSeats.size() > this.maxSeatsPerBooking) {
			throw ServiceException.invalid("At most " + this.maxSeatsPerBooking + " seats per booking");
		}
		Map<String, Integer> seatIndexes = new HashMap<>();
		List<String> seatNames = trip.assignedSeatNames();
		for (int i = 0; i < seatNames.size(); ++i) {
			seatIndexes.put(Sputnik.toLower(seatNames.get(i)), i);
		}
		int desiredIndexes[] = new int[desiredSeats.size()];
		SeatSet seenSeats = SeatSet.EMPTY;
		for (int i = 0; i < desiredSeats.size(); ++i) {
			String seatName = Venera.requireText(desiredSeats.get(i), "seat", 32);
			Integer seatIndex = seatIndexes.get(Sputnik.toLower(seatName));
			if (seatIndex == null) {
				throw ServiceException.invalid("No seat named " + seatName + " on this trip");
			}
			if (seenSeats.get(seatIndex)) {
				throw ServiceException.invalid("Seat " + seatName + " is listed twice");
			}
			seenSeats = seenSeats.or(SeatSet.of(seatIndex));
			desiredIndexes[i] = seatIndex;
		}
		return SeatSet.of(desiredIndexes);
	}
	
	// after departure, cutoff nothing moves anymore, except paying a hold you already have
	private static void requireBeforeCutoff(Trip trip, long now) {
		if (trip.hasSalesClosed(now)) {
			throw ServiceException.failed(ServiceFailure.TRIP_SALES_CLOSED, "Bookings for this trip closed " + trip.bookingCutoffMinutes() + " minutes before departure");
		}
	}
	
	private static void requireAccess(long userId, boolean admin, Booking booking) {
		if (!admin && booking.userId() != userId) {
			throw ServiceException.failed(ServiceFailure.FORBIDDEN, "You do not have access to this booking");
		}
	}
	
	private Booking requireBooking(long bookingId) {
		var booking = bookingRepo.get(bookingId);
		if (booking.isEmpty()) {
			throw ServiceException.notFound("Booking not found");
		}
		return booking.get();
	}
	
	private Trip requireTrip(long tripId) {
		var trip = tripRepo.get(tripId);
		if (trip.isEmpty()) {
			throw ServiceException.notFound("Trip not found");
		}
		return trip.get();
	}
	
	private User requireUser(long userId) {
		var user = userRepo.get(userId);
		if (user.isEmpty()) {
			throw ServiceException.notFound("User not found");
		}
		return user.get();
	}
}
