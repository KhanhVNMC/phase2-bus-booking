package dev.busbooking.support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.busbooking.domain.entities.TripPublicView;
import dev.busbooking.domain.repos.durable.ITripPublicViewRepository;

public class InMemoryTripPublicViewRepository implements ITripPublicViewRepository {
	private final Map<Long, TripPublicView> views = new LinkedHashMap<>();
	private List<Long> searchResultIds;

	public TripPublicView seed(TripPublicView view) {
		views.put(view.trip().id(), view);
		return view;
	}

	public void setSearchResultIds(List<Long> searchResultIds) {
		this.searchResultIds = searchResultIds == null ? null : List.copyOf(searchResultIds);
	}

	@Override
	public List<TripPublicView> getMany(List<Long> tripIds) {
		List<TripPublicView> result = new ArrayList<>();
		for (Long tripId : tripIds) {
			TripPublicView view = views.get(tripId);
			if (view != null) {
				result.add(view);
			}
		}
		return result;
	}

	@Override
	public List<Long> searchIds(Long originId, Long destinationId, Long departureFrom, Long departureTo) {
		if (searchResultIds != null) {
			return searchResultIds;
		}
		List<Long> ids = new ArrayList<>();
		for (TripPublicView view : views.values()) {
			long departure = view.trip().departureTime();
			if (departureFrom != null && departure < departureFrom) {
				continue;
			}
			if (departureTo != null && departure >= departureTo) {
				continue;
			}
			ids.add(view.trip().id());
		}
		return ids;
	}
}
