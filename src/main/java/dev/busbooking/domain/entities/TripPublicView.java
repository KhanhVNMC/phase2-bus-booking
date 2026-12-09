package dev.busbooking.domain.entities;

import java.util.ArrayList;
import java.util.List;

import dev.busbooking.domain.consts.SeatsType;

// one trip plus every name a public reader needs, built by one joined query and cached as one value
// the names can be up to the cache ttl stale, the seats up to one invalidation window
public record TripPublicView(
	Trip trip,
	String originName,
	String destinationName,
	int estimatedDurationMinutes,
	String vehicleType,
	int vehicleSeatCapacity,
	String operatorName
) {
	public int availableSeats() {
		if (trip.seatsType() == SeatsType.OPEN_SEATING) {
			return trip.totalSeats() - trip.openSeatingBooked();
		}
		return trip.totalSeats() - trip.assignedSeatingBooked().popcnt();
	}
	
	// ASSIGNED_SEATING: names of the taken seats, in seat order
	// OPEN_SEATING: empty
	public List<String> bookedSeatNames() {
		if (trip.seatsType() != SeatsType.ASSIGNED_SEATING) {
			return List.of();
		}
		List<String> bookedNames = new ArrayList<>();
		List<String> seatNames = trip.assignedSeatNames();
		for (int i = 0; i < seatNames.size(); ++i) {
			if (trip.assignedSeatingBooked().get(i)) {
				bookedNames.add(seatNames.get(i));
			}
		}
		return bookedNames;
	}
}
