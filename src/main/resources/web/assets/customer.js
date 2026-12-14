// Assisted by: Claude Opus 5.5 via Claude Code
//
// Customer pages: home, search results, seat selection, payment, bookings, account and authentication.

import {
	api, apiPaged, session, render, navigate, isStale, handleSubmit, toast, confirmAction,
	escapeHtml, formatMoney, formatDate, formatDateLong, formatDateTime, formatDuration, timeOf, datePartOf,
	minutesBetween, todayInVietnam, addDays, weekdayShort, nowInVietnamMs,
	badge, icon, loadingMarkup, emptyState, optionList,
	parsePageParam, paginationMarkup, bindPagination,
	BOOKING_STATUS, TRIP_STATUS, SEATS_TYPE, ROLES, initials,
	rememberPaymentLink, paymentLinkFor, ApiError,
} from './core.js';

const SEARCH_PAGE_SIZE = 10;
const BOOKINGS_PAGE_SIZE = 10;

// Matches the backend default MAX_SEATS_PER_BOOKING; the server still enforces its own limit.
const MAX_SEATS_PER_BOOKING = 6;
const PAYMENT_POLL_MS = 3000;

// ---------- Shared data ----------

let locationsPromise = null;

function loadLocations() {
	if (locationsPromise === null) {
		locationsPromise = api('GET', '/locations').catch((error) => {
			locationsPromise = null;
			throw error;
		});
	}
	return locationsPromise;
}

// Trips are fetched one by one for booking lists; the same id is only requested once per page.
async function loadTripsByIds(tripIds) {
	const unique = [];
	for (const tripId of tripIds) {
		if (unique.indexOf(tripId) === -1) {
			unique.push(tripId);
		}
	}
	const trips = {};
	const requests = [];
	for (const tripId of unique) {
		requests.push(api('GET', '/trips/' + encodeURIComponent(tripId)).then((trip) => {
			trips[tripId] = trip;
		}).catch(() => {
			trips[tripId] = null;
		}));
	}
	await Promise.all(requests);
	return trips;
}

function hasDeparted(trip) {
	return Date.parse(trip.departureTime + 'Z') <= nowInVietnamMs();
}

// salesClosed comes from the server: it turns true bookingCutoffMinutes before departure.
function isBookable(trip) {
	return trip.status === 'SCHEDULED' && trip.availableSeats > 0 && !trip.salesClosed;
}

function tripDurationMinutes(trip) {
	if (trip.departureTime && trip.arrivalTime) {
		return minutesBetween(trip.departureTime, trip.arrivalTime);
	}
	return trip.route ? trip.route.estimatedDurationMinutes : 0;
}

// ---------- Search form ----------

// Locations grouped by province, as <optgroup>s.
function locationOptions(locations, selectedId, placeholder) {
	const byProvince = {};
	const provinces = [];
	for (const location of locations) {
		if (byProvince[location.province] === undefined) {
			byProvince[location.province] = [];
			provinces.push(location.province);
		}
		byProvince[location.province].push(location);
	}
	provinces.sort((left, right) => left.localeCompare(right, 'vi'));

	let markup = '<option value="">' + escapeHtml(placeholder) + '</option>';
	for (const province of provinces) {
		markup += '<optgroup label="' + escapeHtml(province) + '">';
		for (const location of byProvince[province]) {
			const selected = String(location.id) === String(selectedId) ? ' selected' : '';
			markup += '<option value="' + escapeHtml(location.id) + '"' + selected + '>' + escapeHtml(location.name) + '</option>';
		}
		markup += '</optgroup>';
	}
	return markup;
}

function searchFormMarkup(locations, values) {
	return '<form class="search-form" id="search-form">'
		+ '<label class="field"><span>Điểm đi</span><select name="from">' + locationOptions(locations, values.from, 'Chọn điểm đi') + '</select></label>'
		+ '<button type="button" class="swap-button" id="swap-locations" title="Đổi chiều" aria-label="Đổi điểm đi và điểm đến">' + icon('swap') + '</button>'
		+ '<label class="field"><span>Điểm đến</span><select name="to">' + locationOptions(locations, values.to, 'Chọn điểm đến') + '</select></label>'
		+ '<label class="field"><span>Ngày đi</span><input type="date" name="date" min="' + todayInVietnam() + '" value="' + escapeHtml(values.date) + '" required></label>'
		+ '<button type="submit" class="button large">' + 'Tìm chuyến' + '</button>'
		+ '</form>';
}

function bindSearchForm() {
	const form = document.getElementById('search-form');
	document.getElementById('swap-locations').addEventListener('click', () => {
		const fromSelect = form.elements.from;
		const toSelect = form.elements.to;
		const fromValue = fromSelect.value;
		fromSelect.value = toSelect.value;
		toSelect.value = fromValue;
	});
	form.addEventListener('submit', (event) => {
		event.preventDefault();
		const values = Object.fromEntries(new FormData(form));
		if (values.from !== '' && values.from === values.to) {
			toast('Điểm đi và điểm đến phải khác nhau.', 'error');
			return;
		}
		navigate('/search?' + new URLSearchParams({ from: values.from, to: values.to, date: values.date || todayInVietnam() }).toString());
	});
}

// ---------- Trip card ----------

function tripCardMarkup(trip) {
	const bookable = isBookable(trip);
	let action;
	if (bookable) {
		action = '<a class="button" href="#/trip/' + encodeURIComponent(trip.id) + '">Chọn chuyến</a>';
	} else if (trip.status !== 'SCHEDULED') {
		action = badge(TRIP_STATUS, trip.status);
	} else if (hasDeparted(trip)) {
		action = '<span class="badge">Đã khởi hành</span>';
	} else if (trip.salesClosed) {
		action = '<span class="badge">Ngừng bán vé</span>';
	} else {
		action = '<span class="badge danger">Hết chỗ</span>';
	}
	const seatsLeftClass = trip.availableSeats > 0 && trip.availableSeats <= 5 ? ' low' : '';
	return '<article class="card trip-card">'
		+ '<div class="trip-main">'
		+ '<div class="trip-operator"><strong>' + escapeHtml(trip.operatorName) + '</strong>'
		+ '<span class="badge">' + escapeHtml(trip.vehicleType) + '</span></div>'
		+ '<div class="trip-timeline">'
		+ '<div class="trip-point"><div class="time">' + timeOf(trip.departureTime) + '</div><div class="place">' + escapeHtml(trip.origin) + '</div></div>'
		+ '<div class="trip-duration">' + formatDuration(tripDurationMinutes(trip)) + '<div class="line"></div>' + formatDate(trip.departureTime) + '</div>'
		+ '<div class="trip-point end"><div class="time">' + timeOf(trip.arrivalTime) + '</div><div class="place">' + escapeHtml(trip.destination) + '</div></div>'
		+ '</div>'
		+ '<div class="trip-meta">'
		+ '<span>' + icon('seat') + escapeHtml(SEATS_TYPE[trip.seatsType] || trip.seatsType) + '</span>'
		+ '<span>' + icon('bus') + trip.totalSeats + ' chỗ</span>'
		+ '</div>'
		+ '</div>'
		+ '<div class="trip-side">'
		+ '<div><div class="price">' + formatMoney(trip.price) + '</div>'
		+ '<div class="seats-left' + seatsLeftClass + '">Còn ' + trip.availableSeats + ' chỗ trống</div></div>'
		+ action
		+ '</div>'
		+ '</article>';
}

// ---------- Home ----------

export async function homePage(context) {
	render('<section class="hero"><div class="container">'
		+ '<h1>Đặt vé xe khách liên tỉnh</h1>'
		+ '<p>Chọn chuyến, chọn chỗ và thanh toán trực tuyến trong vài phút.</p>'
		+ '</div></section>'
		+ '<div class="container">'
		+ '<div class="card search-card" id="search-card">' + loadingMarkup('Đang tải danh sách địa điểm...') + '</div>'
		+ '<section class="section"><div class="section-head"><h2>Chuyến sắp khởi hành</h2><span class="muted small" id="upcoming-date"></span></div><div id="upcoming">' + loadingMarkup() + '</div></section>'
		+ '<section class="section feature-grid">'
		+ featureMarkup('seat', 'Chọn chỗ ngồi', 'Xem sơ đồ ghế theo thời gian thực và chọn đúng vị trí bạn muốn.')
		+ featureMarkup('shield', 'Giữ chỗ an toàn', 'Ghế được giữ riêng cho bạn trong lúc thanh toán, không lo bị đặt trùng.')
		+ featureMarkup('ticket', 'Vé điện tử', 'Nhận mã vé ngay sau khi thanh toán, huỷ vé trực tuyến khi cần.')
		+ '</section>'
		+ '</div>');

	const locations = await loadLocations();
	if (isStale(context.version)) {
		return;
	}
	document.getElementById('search-card').innerHTML = searchFormMarkup(locations, { from: '', to: '', date: todayInVietnam() });
	bindSearchForm();

	// Upcoming trips: today first, then tomorrow if today has nothing left.
	const upcoming = document.getElementById('upcoming');
	let dayShown = todayInVietnam();
	let trips = await api('GET', '/trips?departureDate=' + dayShown);
	let bookable = trips.filter(isBookable);
	if (bookable.length === 0) {
		dayShown = addDays(dayShown, 1);
		trips = await api('GET', '/trips?departureDate=' + dayShown);
		bookable = trips.filter(isBookable);
	}
	if (isStale(context.version)) {
		return;
	}
	bookable.sort((left, right) => left.departureTime.localeCompare(right.departureTime));
	document.getElementById('upcoming-date').textContent = formatDateLong(dayShown);
	if (bookable.length === 0) {
		upcoming.innerHTML = '<div class="card">' + emptyState('calendar', 'Chưa có chuyến nào', 'Hôm nay và ngày mai chưa có chuyến còn chỗ. Hãy thử tìm theo ngày khác.') + '</div>';
		return;
	}
	let markup = '';
	for (const trip of bookable.slice(0, 5)) {
		markup += tripCardMarkup(trip);
	}
	upcoming.innerHTML = markup;
}

function featureMarkup(iconName, title, text) {
	return '<div class="card feature"><span class="feature-icon">' + icon(iconName) + '</span><h3>' + escapeHtml(title) + '</h3><p class="muted">' + escapeHtml(text) + '</p></div>';
}

// ---------- Search results ----------

const TIME_BUCKETS = [
	{ id: 'night', label: 'Rạng sáng (00:00 - 06:00)', from: 0, to: 6 },
	{ id: 'morning', label: 'Buổi sáng (06:00 - 12:00)', from: 6, to: 12 },
	{ id: 'afternoon', label: 'Buổi chiều (12:00 - 18:00)', from: 12, to: 18 },
	{ id: 'evening', label: 'Buổi tối (18:00 - 24:00)', from: 18, to: 24 },
];

const SORTS = [
	{ id: 'earliest', label: 'Giờ đi sớm nhất' },
	{ id: 'latest', label: 'Giờ đi muộn nhất' },
	{ id: 'cheapest', label: 'Giá thấp nhất' },
	{ id: 'priciest', label: 'Giá cao nhất' },
	{ id: 'seats', label: 'Nhiều chỗ trống' },
];

export async function searchPage(context) {
	const from = context.query.get('from') || '';
	const to = context.query.get('to') || '';
	let date = context.query.get('date') || todayInVietnam();
	if (date < todayInVietnam()) {
		date = todayInVietnam();
	}

	render('<div class="search-summary"><div class="container" id="summary-form">' + loadingMarkup() + '</div></div>'
		+ '<div class="container"><div class="date-strip" id="date-strip"></div><div id="results">' + loadingMarkup('Đang tìm chuyến...') + '</div></div>');

	const locations = await loadLocations();
	if (isStale(context.version)) {
		return;
	}
	document.getElementById('summary-form').innerHTML = searchFormMarkup(locations, { from: from, to: to, date: date });
	bindSearchForm();
	renderDateStrip(from, to, date);

	const page = parsePageParam(context.query.get('page'));
	const params = new URLSearchParams({ departureDate: date, page: String(page), size: String(SEARCH_PAGE_SIZE) });
	if (from !== '') {
		params.set('originId', from);
	}
	if (to !== '') {
		params.set('destinationId', to);
	}
	const { data: trips, totalItems } = await apiPaged('GET', '/trips?' + params.toString());
	if (isStale(context.version)) {
		return;
	}

	const fromName = locationName(locations, from, 'Mọi điểm đi');
	const toName = locationName(locations, to, 'mọi điểm đến');
	renderResults(trips, fromName + ' → ' + toName, date, {
		page: page,
		pageSize: SEARCH_PAGE_SIZE,
		totalItems: totalItems,
		onPageChange: (nextPage) => {
			const nextParams = new URLSearchParams({ from: from, to: to, date: date });
			if (nextPage > 0) {
				nextParams.set('page', String(nextPage));
			}
			navigate('/search?' + nextParams.toString());
		},
	});
}

function locationName(locations, locationId, fallback) {
	for (const location of locations) {
		if (String(location.id) === String(locationId)) {
			return location.name;
		}
	}
	return fallback;
}

function renderDateStrip(from, to, selectedDate) {
	const today = todayInVietnam();
	let start = addDays(selectedDate, -3);
	if (start < today) {
		start = today;
	}
	let markup = '';
	for (let i = 0; i < 7; ++i) {
		const day = addDays(start, i);
		const active = day === selectedDate ? ' active' : '';
		const label = day === today ? 'Hôm nay' : weekdayShort(day);
		markup += '<button class="date-chip' + active + '" data-date="' + day + '"><span class="weekday">' + label + '</span>' + formatDate(day).slice(0, 5) + '</button>';
	}
	const strip = document.getElementById('date-strip');
	strip.innerHTML = markup;
	for (const chip of strip.querySelectorAll('.date-chip')) {
		chip.addEventListener('click', () => {
			navigate('/search?' + new URLSearchParams({ from: from, to: to, date: chip.dataset.date }).toString());
		});
	}
}

function renderResults(trips, routeTitle, date, paging) {
	const operators = [];
	for (const trip of trips) {
		if (operators.indexOf(trip.operatorName) === -1) {
			operators.push(trip.operatorName);
		}
	}
	operators.sort((left, right) => left.localeCompare(right, 'vi'));

	const state = { sort: 'earliest', operators: [], buckets: [], assignedOnly: false, availableOnly: true };
	const results = document.getElementById('results');

	if (trips.length === 0) {
		results.innerHTML = '<div class="card" style="margin-top:16px">' + emptyState('search', 'Không có chuyến phù hợp', 'Chưa có chuyến nào cho ' + routeTitle + ' vào ' + formatDateLong(date) + '. Hãy thử ngày khác.') + '</div>';
		return;
	}

	let operatorChecks = '';
	for (const operator of operators) {
		operatorChecks += '<label class="check"><input type="checkbox" name="operator" value="' + escapeHtml(operator) + '">' + escapeHtml(operator) + '</label>';
	}
	let bucketChecks = '';
	for (const bucket of TIME_BUCKETS) {
		bucketChecks += '<label class="check"><input type="checkbox" name="bucket" value="' + bucket.id + '">' + escapeHtml(bucket.label) + '</label>';
	}
	let sortTabs = '';
	for (const sort of SORTS) {
		sortTabs += '<button class="sort-tab' + (sort.id === state.sort ? ' active' : '') + '" data-sort="' + sort.id + '">' + escapeHtml(sort.label) + '</button>';
	}

	results.innerHTML = '<div class="results-layout">'
		+ '<aside class="card filter-panel" id="filters">'
		+ '<div class="filter-group row-between"><h3 style="margin:0">Bộ lọc</h3><button class="button ghost small" id="clear-filters">Xoá lọc</button></div>'
		+ '<div class="filter-group"><h3>Giờ khởi hành</h3>' + bucketChecks + '</div>'
		+ '<div class="filter-group"><h3>Nhà xe</h3>' + operatorChecks + '</div>'
		+ '<div class="filter-group"><h3>Tiện ích</h3>'
		+ '<label class="check"><input type="checkbox" name="assignedOnly">Chọn được chỗ ngồi</label>'
		+ '<label class="check"><input type="checkbox" name="availableOnly" checked>Chỉ chuyến còn chỗ</label>'
		+ '</div>'
		+ '</aside>'
		+ '<section>'
		+ '<div class="results-toolbar"><div><h2>' + escapeHtml(routeTitle) + '</h2><p class="muted small" id="result-count"></p></div>'
		+ '<div class="sort-tabs">' + sortTabs + '</div></div>'
		+ '<div id="trip-list"></div>'
		+ '</section>'
		+ '</div>';

	const filters = document.getElementById('filters');
	const draw = () => drawTripList(trips, state);
	filters.addEventListener('change', () => {
		state.operators = checkedValues(filters, 'operator');
		state.buckets = checkedValues(filters, 'bucket');
		state.assignedOnly = filters.querySelector('[name="assignedOnly"]').checked;
		state.availableOnly = filters.querySelector('[name="availableOnly"]').checked;
		draw();
	});
	document.getElementById('clear-filters').addEventListener('click', () => {
		for (const input of filters.querySelectorAll('input[type="checkbox"]')) {
			input.checked = input.name === 'availableOnly';
		}
		filters.dispatchEvent(new Event('change'));
	});
	for (const tab of results.querySelectorAll('.sort-tab')) {
		tab.addEventListener('click', () => {
			state.sort = tab.dataset.sort;
			for (const other of results.querySelectorAll('.sort-tab')) {
				other.classList.toggle('active', other === tab);
			}
			draw();
		});
	}
	draw();
	if (paging) {
		const paginationHtml = paginationMarkup(paging.page, paging.pageSize, paging.totalItems);
		if (paginationHtml !== '') {
			const pager = document.createElement('div');
			pager.innerHTML = paginationHtml;
			results.appendChild(pager);
			bindPagination(pager, paging.onPageChange);
		}
	}
}

function checkedValues(container, name) {
	const values = [];
	for (const input of container.querySelectorAll('input[name="' + name + '"]:checked')) {
		values.push(input.value);
	}
	return values;
}

function drawTripList(trips, state) {
	const visible = [];
	for (const trip of trips) {
		if (state.operators.length > 0 && state.operators.indexOf(trip.operatorName) === -1) {
			continue;
		}
		if (state.assignedOnly && trip.seatsType !== 'ASSIGNED_SEATING') {
			continue;
		}
		// "Còn chỗ" filters on seats only; trips past the sales cutoff stay listed with their badge.
		if (state.availableOnly && (trip.status !== 'SCHEDULED' || trip.availableSeats === 0)) {
			continue;
		}
		if (state.buckets.length > 0) {
			const hour = Number(timeOf(trip.departureTime).slice(0, 2));
			let inBucket = false;
			for (const bucket of TIME_BUCKETS) {
				if (state.buckets.indexOf(bucket.id) !== -1 && hour >= bucket.from && hour < bucket.to) {
					inBucket = true;
				}
			}
			if (!inBucket) {
				continue;
			}
		}
		visible.push(trip);
	}

	visible.sort((left, right) => {
		if (state.sort === 'latest') {
			return right.departureTime.localeCompare(left.departureTime);
		}
		if (state.sort === 'cheapest') {
			return left.price - right.price;
		}
		if (state.sort === 'priciest') {
			return right.price - left.price;
		}
		if (state.sort === 'seats') {
			return right.availableSeats - left.availableSeats;
		}
		return left.departureTime.localeCompare(right.departureTime);
	});

	document.getElementById('result-count').textContent = visible.length + ' / ' + trips.length + ' chuyến';
	const list = document.getElementById('trip-list');
	if (visible.length === 0) {
		list.innerHTML = '<div class="card">' + emptyState('search', 'Không có chuyến khớp bộ lọc', 'Bỏ bớt bộ lọc để xem thêm chuyến.') + '</div>';
		return;
	}
	let markup = '';
	for (const trip of visible) {
		markup += tripCardMarkup(trip);
	}
	list.innerHTML = markup;
}

// ---------- Trip detail: seats and passenger ----------

function stepsMarkup(currentStep) {
	const labels = ['Chọn chuyến', 'Chọn chỗ & thông tin', 'Thanh toán'];
	let markup = '<ol class="steps">';
	for (let i = 0; i < labels.length; ++i) {
		const step = i + 1;
		let stateClass = '';
		if (step < currentStep) {
			stateClass = ' done';
		} else if (step === currentStep) {
			stateClass = ' current';
		}
		markup += '<li class="step' + stateClass + '"><span class="step-number">' + (step < currentStep ? '✓' : step) + '</span>' + labels[i] + '</li>';
	}
	return markup + '</ol>';
}

function tripHeaderMarkup(trip) {
	return '<div class="trip-header">'
		+ '<div class="row-between"><div class="trip-operator"><strong>' + escapeHtml(trip.operatorName) + '</strong><span class="badge">' + escapeHtml(trip.vehicleType) + '</span></div>'
		+ badge(TRIP_STATUS, trip.status) + '</div>'
		+ '<div class="trip-timeline">'
		+ '<div class="trip-point"><div class="time">' + timeOf(trip.departureTime) + '</div><div class="place">' + escapeHtml(trip.origin) + '</div></div>'
		+ '<div class="trip-duration">' + formatDuration(tripDurationMinutes(trip)) + '<div class="line"></div>' + formatDateLong(trip.departureTime) + '</div>'
		+ '<div class="trip-point end"><div class="time">' + timeOf(trip.arrivalTime) + '</div><div class="place">' + escapeHtml(trip.destination) + '</div></div>'
		+ '</div></div>';
}

// Seats named like "A01", "B12" are grouped into decks by their letter prefix.
function groupSeatsIntoDecks(seatNames) {
	const decks = [];
	const deckByPrefix = {};
	for (const seatName of seatNames) {
		const prefixMatch = /^[A-Za-z]+/.exec(seatName);
		const prefix = prefixMatch === null ? '' : prefixMatch[0].toUpperCase();
		if (deckByPrefix[prefix] === undefined) {
			deckByPrefix[prefix] = { prefix: prefix, seats: [] };
			decks.push(deckByPrefix[prefix]);
		}
		deckByPrefix[prefix].seats.push(seatName);
	}
	return decks;
}

function seatMapMarkup(trip, selectedSeats) {
	const decks = groupSeatsIntoDecks(trip.assignedSeatNames);
	let markup = '<div class="deck-list">';
	for (const deck of decks) {
		let title = 'Sơ đồ ghế';
		if (decks.length > 1) {
			title = deck.prefix === '' ? 'Khu khác' : 'Khu ' + deck.prefix;
		}
		markup += '<div class="deck"><div class="deck-title"><span>' + escapeHtml(title) + '</span><span class="deck-driver">Đầu xe</span></div><div class="seat-grid">';
		for (let i = 0; i < deck.seats.length; ++i) {
			// Two seats, an aisle, two seats.
			if (i % 4 === 2) {
				markup += '<span></span>';
			}
			const seatName = deck.seats[i];
			const taken = trip.bookedSeatNames.indexOf(seatName) !== -1;
			const selected = selectedSeats.indexOf(seatName) !== -1;
			markup += '<button type="button" class="seat' + (selected ? ' selected' : '') + '" data-seat="' + escapeHtml(seatName) + '"'
				+ (taken ? ' disabled title="Đã có người đặt"' : ' title="Ghế ' + escapeHtml(seatName) + '"') + '>' + escapeHtml(seatName) + '</button>';
		}
		markup += '</div></div>';
	}
	return markup + '</div>';
}

export async function tripPage(context) {
	render('<div class="container page">' + loadingMarkup('Đang tải thông tin chuyến...') + '</div>');
	const trip = await api('GET', '/trips/' + encodeURIComponent(context.params.tripId));
	if (isStale(context.version)) {
		return;
	}

	const assigned = trip.seatsType === 'ASSIGNED_SEATING';
	const bookable = isBookable(trip);
	const user = session.user;
	const state = { seats: [], quantity: 1 };
	const maxQuantity = Math.min(MAX_SEATS_PER_BOOKING, trip.availableSeats);

	let seatSection;
	if (assigned) {
		seatSection = '<div class="card-head"><h2>Chọn chỗ ngồi</h2><div class="seat-legend">'
			+ '<span><i class="legend-swatch"></i>Còn trống</span><span><i class="legend-swatch selected"></i>Đang chọn</span><span><i class="legend-swatch taken"></i>Đã đặt</span>'
			+ '</div></div><div class="card-body stack"><div id="seat-map">' + seatMapMarkup(trip, state.seats) + '</div>'
			+ '<p class="muted small">Chọn tối đa ' + MAX_SEATS_PER_BOOKING + ' ghế cho mỗi lần đặt.</p></div>';
	} else {
		seatSection = '<div class="card-head"><h2>Số lượng vé</h2></div><div class="card-body stack">'
			+ '<p class="muted">Chuyến này không chọn chỗ trước; nhà xe xếp chỗ khi lên xe.</p>'
			+ '<div class="row"><div class="quantity-picker"><button type="button" id="quantity-minus" aria-label="Bớt một vé">−</button><output id="quantity">1</output><button type="button" id="quantity-plus" aria-label="Thêm một vé">+</button></div>'
			+ '<span class="muted small">Tối đa ' + maxQuantity + ' vé</span></div></div>';
	}

	let blockedNotice = '';
	if (!bookable) {
		blockedNotice = '<div class="notice warning">Chuyến này hiện không nhận đặt vé (' + (trip.status !== 'SCHEDULED' ? TRIP_STATUS[trip.status].label.toLowerCase() : (hasDeparted(trip) ? 'đã khởi hành' : (trip.salesClosed ? 'đã ngừng bán vé trước giờ khởi hành' : 'hết chỗ'))) + ').</div>';
	} else if (session.isAdmin()) {
		blockedNotice = '<div class="notice">Tài khoản quản trị không thể đặt vé. Hãy đăng nhập bằng tài khoản khách hàng.</div>';
	}

	render('<div class="container page">' + stepsMarkup(2)
		+ '<div class="booking-layout">'
		+ '<div class="stack">'
		+ '<div class="card"><div class="card-body">' + tripHeaderMarkup(trip) + '</div></div>'
		+ blockedNotice
		+ '<div class="card">' + seatSection + '</div>'
		+ '<div class="card"><div class="card-head"><h2>Thông tin hành khách</h2></div><div class="card-body">'
		+ '<form id="passenger-form" class="form-grid" novalidate>'
		+ '<label class="field"><span>Họ và tên</span><input name="passengerName" autocomplete="name" required maxlength="100" value="' + escapeHtml(user ? user.fullName : '') + '"></label>'
		+ '<label class="field"><span>Số điện thoại</span><input name="passengerPhone" type="tel" autocomplete="tel" required pattern="0[0-9]{9,10}" value="' + escapeHtml(user ? user.phone : '') + '"><span class="hint">Nhà xe sẽ liên hệ qua số này.</span></label>'
		+ '</form></div></div>'
		+ '</div>'
		+ '<aside class="card summary-panel"><div class="card-head"><h2>Tóm tắt</h2></div><div class="card-body">'
		+ '<dl class="summary-list">'
		+ '<div><dt>Tuyến</dt><dd>' + escapeHtml(trip.origin) + ' → ' + escapeHtml(trip.destination) + '</dd></div>'
		+ '<div><dt>Khởi hành</dt><dd>' + formatDateTime(trip.departureTime) + '</dd></div>'
		+ '<div><dt>Nhà xe</dt><dd>' + escapeHtml(trip.operatorName) + '</dd></div>'
		+ '<div><dt>Giá vé</dt><dd>' + formatMoney(trip.price) + '</dd></div>'
		+ '<div><dt>' + (assigned ? 'Ghế' : 'Số vé') + '</dt><dd id="summary-seats">-</dd></div>'
		+ '</dl>'
		+ '<div class="summary-total"><span class="strong">Tổng tiền</span><span class="price" id="summary-total">' + formatMoney(0) + '</span></div>'
		+ '<div class="form-error" id="booking-error" style="margin-top:14px"></div>'
		+ '<button class="button large block" id="book-button" style="margin-top:14px">Tiếp tục thanh toán</button>'
		+ '<p class="muted small" style="margin-top:10px">Ghế được giữ cho bạn trong thời gian thanh toán.</p>'
		+ '</div></aside>'
		+ '</div></div>');

	const bookButton = document.getElementById('book-button');
	const updateSummary = () => {
		const count = assigned ? state.seats.length : state.quantity;
		document.getElementById('summary-seats').textContent = assigned ? (state.seats.length === 0 ? '-' : state.seats.join(', ')) : String(state.quantity);
		document.getElementById('summary-total').textContent = formatMoney(count * trip.price);
		if (!session.isLoggedIn()) {
			bookButton.textContent = 'Đăng nhập để đặt vé';
		}
		bookButton.disabled = !bookable || session.isAdmin() || count === 0;
	};

	if (assigned) {
		document.getElementById('seat-map').addEventListener('click', (event) => {
			const seatButton = event.target.closest('.seat');
			if (seatButton === null || seatButton.disabled || !bookable) {
				return;
			}
			const seatName = seatButton.dataset.seat;
			const position = state.seats.indexOf(seatName);
			if (position !== -1) {
				state.seats.splice(position, 1);
			} else if (state.seats.length >= MAX_SEATS_PER_BOOKING) {
				toast('Mỗi lần đặt tối đa ' + MAX_SEATS_PER_BOOKING + ' ghế.', 'error');
				return;
			} else {
				state.seats.push(seatName);
			}
			seatButton.classList.toggle('selected', position === -1);
			updateSummary();
		});
	} else {
		const output = document.getElementById('quantity');
		const minus = document.getElementById('quantity-minus');
		const plus = document.getElementById('quantity-plus');
		const syncQuantity = () => {
			output.textContent = String(state.quantity);
			minus.disabled = state.quantity <= 1;
			plus.disabled = state.quantity >= maxQuantity;
			updateSummary();
		};
		minus.addEventListener('click', () => {
			state.quantity = Math.max(1, state.quantity - 1);
			syncQuantity();
		});
		plus.addEventListener('click', () => {
			state.quantity = Math.min(maxQuantity, state.quantity + 1);
			syncQuantity();
		});
		syncQuantity();
	}
	updateSummary();

	bookButton.addEventListener('click', async () => {
		if (!session.isLoggedIn()) {
			navigate('/login?next=' + encodeURIComponent('/trip/' + trip.id));
			return;
		}
		const form = document.getElementById('passenger-form');
		const errorBox = document.getElementById('booking-error');
		errorBox.textContent = '';
		if (!form.reportValidity()) {
			return;
		}
		const values = Object.fromEntries(new FormData(form));
		const body = { tripId: trip.id, passengerName: values.passengerName.trim(), passengerPhone: values.passengerPhone.trim() };
		if (assigned) {
			body.seats = state.seats;
		} else {
			body.quantity = state.quantity;
		}
		bookButton.disabled = true;
		bookButton.textContent = 'Đang giữ chỗ...';
		try {
			const booking = await api('POST', '/v2/bookings', body);
			if (booking.paymentUrl) {
				rememberPaymentLink(booking.id, booking.paymentUrl);
			}
			navigate('/bookings/' + booking.id + '/payment');
		} catch (error) {
			errorBox.textContent = error.message;
			bookButton.textContent = 'Tiếp tục thanh toán';
			bookButton.disabled = false;
			// Seats moved under us: redraw the map with the current state.
			if (error instanceof ApiError && error.code === 'INSUFFICIENT_SEATS' && assigned) {
				const fresh = await api('GET', '/trips/' + encodeURIComponent(trip.id));
				trip.bookedSeatNames = fresh.bookedSeatNames;
				state.seats = state.seats.filter((seatName) => fresh.bookedSeatNames.indexOf(seatName) === -1);
				document.getElementById('seat-map').innerHTML = seatMapMarkup(trip, state.seats);
				updateSummary();
			}
		}
	});
}

// ---------- Ticket ----------

function ticketMarkup(booking, trip) {
	let seatsMarkup;
	if (booking.seats && booking.seats.length > 0) {
		seatsMarkup = '<div class="seat-tags">';
		for (const seatName of booking.seats) {
			seatsMarkup += '<span class="seat-tag">' + escapeHtml(seatName) + '</span>';
		}
		seatsMarkup += '</div>';
	} else {
		seatsMarkup = booking.quantity + ' vé (không chọn chỗ)';
	}
	const tripPart = trip === null
		? '<div class="notice warning">Không tải được thông tin chuyến.</div>'
		: tripHeaderMarkup(trip);
	return '<article class="card ticket">'
		+ '<div class="ticket-head"><div><div class="muted small">Mã đặt vé</div><div class="ticket-code">' + escapeHtml(booking.bookingCode) + '</div></div>'
		+ badge(BOOKING_STATUS, booking.status) + '</div>'
		+ '<div class="ticket-body">'
		+ tripPart
		+ '<dl class="ticket-grid">'
		+ '<div><dt>Hành khách</dt><dd>' + escapeHtml(booking.passengerName) + '</dd></div>'
		+ '<div><dt>Số điện thoại</dt><dd>' + escapeHtml(booking.passengerPhone) + '</dd></div>'
		+ '<div><dt>Chỗ ngồi</dt><dd>' + seatsMarkup + '</dd></div>'
		+ '<div><dt>Đơn giá</dt><dd>' + (booking.unitPrice !== undefined ? formatMoney(booking.unitPrice) : '-') + '</dd></div>'
		+ '<div><dt>Tổng tiền</dt><dd class="price">' + formatMoney(booking.totalAmount) + '</dd></div>'
		+ '<div><dt>' + (booking.bookedAt ? 'Thanh toán lúc' : 'Giữ chỗ lúc') + '</dt><dd>' + formatDateTime(booking.bookedAt || booking.paymentStartTime) + '</dd></div>'
		+ '</dl>'
		+ '</div></article>';
}

// The server refuses every cancellation, holds included, once sales close.
function canCancel(booking, trip) {
	if (trip === null || trip.salesClosed) {
		return false;
	}
	if (booking.status === 'PAYMENT_HOLDING') {
		return true;
	}
	return booking.status === 'CONFIRMED' && trip.status === 'SCHEDULED';
}

async function cancelBooking(booking) {
	const paid = booking.status === 'CONFIRMED';
	const confirmed = await confirmAction(
		paid ? 'Huỷ vé đã thanh toán?' : 'Huỷ giữ chỗ?',
		paid ? 'Vé ' + booking.bookingCode + ' sẽ bị huỷ và tiền được hoàn lại theo phương thức đã thanh toán. Thao tác này không thể hoàn tác.'
			: 'Các ghế đang giữ cho đơn ' + booking.bookingCode + ' sẽ được trả lại.',
		paid ? 'Huỷ vé' : 'Huỷ giữ chỗ',
		true,
	);
	if (!confirmed) {
		return false;
	}
	await api('DELETE', '/bookings/' + encodeURIComponent(booking.id));
	toast(paid ? 'Đã huỷ vé. Tiền sẽ được hoàn lại.' : 'Đã huỷ giữ chỗ.', 'success');
	return true;
}

// ---------- Payment ----------

export async function paymentPage(context) {
	const bookingId = context.params.bookingId;
	render('<div class="container page">' + loadingMarkup('Đang tải đơn đặt vé...') + '</div>');
	let booking = await api('GET', '/bookings/' + encodeURIComponent(bookingId));
	const trip = (await loadTripsByIds([booking.tripId]))[booking.tripId];
	if (isStale(context.version)) {
		return;
	}

	let paymentWindow = null;
	const draw = () => {
		const paymentUrl = paymentLinkFor(booking.id);
		let statusCard;
		if (booking.status === 'PAYMENT_HOLDING') {
			let payAction;
			if (paymentUrl !== null && /^https?:\/\//.test(paymentUrl)) {
				payAction = '<button class="button large" id="open-payment">Thanh toán ngay</button>';
			} else if (paymentUrl !== null) {
				payAction = '<div class="notice warning">Cổng thanh toán đang ở chế độ giả lập nên liên kết không mở được: <span class="mono">' + escapeHtml(paymentUrl) + '</span></div>';
			} else {
				payAction = '<div class="notice warning">Liên kết thanh toán chỉ hiển thị trên trình duyệt đã đặt vé. Nếu không còn liên kết, hãy huỷ giữ chỗ và đặt lại.</div>';
			}
			statusCard = '<div class="payment-status">'
				+ '<span class="status-icon waiting">' + icon('hourglass') + '</span>'
				+ '<h1>Đang chờ thanh toán</h1>'
				+ '<p class="muted">Hoàn tất thanh toán <strong>' + formatMoney(booking.totalAmount) + '</strong> cho đơn <span class="mono">' + escapeHtml(booking.bookingCode) + '</span>. Trang này tự cập nhật khi thanh toán thành công.</p>'
				+ payAction
				+ '<p class="muted small"><span class="spinner" style="display:inline-block;vertical-align:-4px;margin-right:6px;width:14px;height:14px"></span>Đang chờ xác nhận từ cổng thanh toán...</p>'
				+ '</div>';
		} else if (booking.status === 'CONFIRMED') {
			statusCard = '<div class="payment-status">'
				+ '<span class="status-icon success">' + icon('check') + '</span>'
				+ '<h1>Đặt vé thành công</h1>'
				+ '<p class="muted">Vé của bạn đã được xác nhận. Vui lòng có mặt tại điểm đón trước giờ khởi hành 15 phút.</p>'
				+ '</div>';
		} else {
			statusCard = '<div class="payment-status">'
				+ '<span class="status-icon failed">' + icon('cross') + '</span>'
				+ '<h1>' + (booking.status === 'CANCELLED' ? 'Đơn đã bị huỷ' : 'Thanh toán không thành công') + '</h1>'
				+ '<p class="muted">Ghế đã được trả lại. Bạn có thể đặt lại chuyến này nếu còn chỗ.</p>'
				+ (trip !== null ? '<a class="button" href="#/trip/' + encodeURIComponent(trip.id) + '">Đặt lại chuyến này</a>' : '')
				+ '</div>';
		}

		let actions = '<a class="button secondary" href="#/bookings">Vé của tôi</a>';
		if (booking.status === 'CONFIRMED') {
			actions += '<button class="button secondary" id="print-ticket">In vé</button>';
		}
		if (canCancel(booking, trip)) {
			actions += '<button class="button danger" id="cancel-booking">' + (booking.status === 'CONFIRMED' ? 'Huỷ vé' : 'Huỷ giữ chỗ') + '</button>';
		}

		render('<div class="container page payment-layout">' + stepsMarkup(booking.status === 'CONFIRMED' ? 4 : 3)
			+ '<div class="stack">'
			+ '<div class="card no-print">' + statusCard + '</div>'
			+ ticketMarkup(booking, trip)
			+ '<div class="row no-print">' + actions + '</div>'
			+ '</div></div>');

		const openPayment = document.getElementById('open-payment');
		if (openPayment !== null) {
			openPayment.addEventListener('click', () => {
				// The gateway opens in a browser popup centred over this window; this page keeps polling.
				if (paymentWindow !== null && !paymentWindow.closed) {
					paymentWindow.focus();
					return;
				}
				const width = 520;
				const height = 720;
				const left = Math.round(window.screenX + (window.outerWidth - width) / 2);
				const top = Math.round(window.screenY + (window.outerHeight - height) / 2);
				paymentWindow = window.open(paymentLinkFor(booking.id), 'busbooking-payment',
					'popup=yes,width=' + width + ',height=' + height + ',left=' + left + ',top=' + top);
				if (paymentWindow === null) {
					toast('Trình duyệt đã chặn cửa sổ thanh toán. Hãy cho phép popup rồi thử lại.', 'error');
				}
			});
		}

		const printButton = document.getElementById('print-ticket');
		if (printButton !== null) {
			printButton.addEventListener('click', () => window.print());
		}
		const cancelButton = document.getElementById('cancel-booking');
		if (cancelButton !== null) {
			cancelButton.addEventListener('click', async () => {
				try {
					if (await cancelBooking(booking)) {
						booking = await api('GET', '/bookings/' + encodeURIComponent(booking.id));
						if (!isStale(context.version)) {
							draw();
						}
					}
				} catch (error) {
					toast(error.message, 'error');
				}
			});
		}
	};
	draw();

	// Poll while the hold is open; stop when the page changes or the booking settles.
	while (booking.status === 'PAYMENT_HOLDING') {
		await new Promise((resolve) => setTimeout(resolve, PAYMENT_POLL_MS));
		if (isStale(context.version)) {
			return;
		}
		let fresh;
		try {
			fresh = await api('GET', '/bookings/' + encodeURIComponent(booking.id));
		} catch (error) {
			continue;
		}
		if (isStale(context.version)) {
			return;
		}
		if (fresh.status !== booking.status) {
			// Leaves the gateway's own result visible for a moment before the popup is closed.
			if (paymentWindow !== null && !paymentWindow.closed) {
				await new Promise((resolve) => setTimeout(resolve, 1500));
				paymentWindow.close();
				if (isStale(context.version)) {
					return;
				}
			}
			booking = fresh;
			draw();
			if (booking.status === 'CONFIRMED') {
				toast('Thanh toán thành công!', 'success');
			}
		}
	}
}

// ---------- My bookings ----------

const BOOKING_TABS = [
	{ id: 'upcoming', label: 'Sắp đi' },
	{ id: 'holding', label: 'Chờ thanh toán' },
	{ id: 'past', label: 'Đã đi' },
	{ id: 'cancelled', label: 'Đã huỷ' },
	{ id: 'all', label: 'Tất cả' },
];

function bookingTab(booking, trip) {
	if (booking.status === 'PAYMENT_HOLDING') {
		return 'holding';
	}
	if (booking.status === 'CANCELLED' || booking.status === 'ABANDONED_PAYMENT') {
		return 'cancelled';
	}
	if (trip !== null && (hasDeparted(trip) || trip.status === 'COMPLETED')) {
		return 'past';
	}
	return 'upcoming';
}

export async function bookingsPage(context) {
	render('<div class="container page"><div class="page-head"><div><h1>Vé của tôi</h1><p class="muted">Theo dõi, thanh toán và huỷ các đơn đặt vé.</p></div></div>'
		+ '<div id="bookings">' + loadingMarkup('Đang tải danh sách vé...') + '</div></div>');

	const page = parsePageParam(context.query.get('page'));
	const { data: bookings, totalItems } = await apiPaged('GET', '/users/me/bookings?page=' + page + '&size=' + BOOKINGS_PAGE_SIZE);
	const tripIds = [];
	for (const booking of bookings) {
		tripIds.push(booking.tripId);
	}
	const trips = await loadTripsByIds(tripIds);
	if (isStale(context.version)) {
		return;
	}

	const container = document.getElementById('bookings');
	if (bookings.length === 0) {
		container.innerHTML = '<div class="card">' + emptyState('ticket', 'Bạn chưa có vé nào', 'Tìm chuyến xe phù hợp và đặt vé ngay.', '<a class="button" href="#/">Tìm chuyến</a>') + '</div>';
		return;
	}

	// Newest first.
	bookings.sort((left, right) => String(right.paymentStartTime || right.bookedAt).localeCompare(String(left.paymentStartTime || left.bookedAt)));

	const counts = { all: bookings.length };
	for (const booking of bookings) {
		const tab = bookingTab(booking, trips[booking.tripId]);
		counts[tab] = (counts[tab] || 0) + 1;
	}
	let activeTab = context.query.get('tab') || (counts.holding ? 'holding' : 'upcoming');

	const draw = () => {
		let tabsMarkup = '<div class="tabs">';
		for (const tab of BOOKING_TABS) {
			tabsMarkup += '<button class="tab' + (tab.id === activeTab ? ' active' : '') + '" data-tab="' + tab.id + '">' + tab.label + '<span class="count">' + (counts[tab.id] || 0) + '</span></button>';
		}
		tabsMarkup += '</div>';

		let items = '';
		for (const booking of bookings) {
			const trip = trips[booking.tripId];
			if (activeTab !== 'all' && bookingTab(booking, trip) !== activeTab) {
				continue;
			}
			items += bookingItemMarkup(booking, trip);
		}
		if (items === '') {
			items = emptyState('ticket', 'Không có vé nào ở mục này', 'Các đơn đặt vé phù hợp sẽ hiển thị tại đây.');
		}
		container.innerHTML = tabsMarkup + '<div class="card">' + items
			+ paginationMarkup(page, BOOKINGS_PAGE_SIZE, totalItems) + '</div>';
		bindPagination(container, (nextPage) => {
			const nextParams = new URLSearchParams();
			if (nextPage > 0) {
				nextParams.set('page', String(nextPage));
			}
			if (activeTab) {
				nextParams.set('tab', activeTab);
			}
			const qs = nextParams.toString();
			navigate('/bookings' + (qs ? '?' + qs : ''));
		});

		for (const tabButton of container.querySelectorAll('.tab')) {
			tabButton.addEventListener('click', () => {
				activeTab = tabButton.dataset.tab;
				draw();
			});
		}
		for (const cancelButton of container.querySelectorAll('[data-cancel]')) {
			cancelButton.addEventListener('click', async () => {
				const booking = bookings.find((candidate) => candidate.id === cancelButton.dataset.cancel);
				try {
					if (await cancelBooking(booking)) {
						bookingsPage(context);
					}
				} catch (error) {
					toast(error.message, 'error');
				}
			});
		}
	};
	draw();
}

function bookingItemMarkup(booking, trip) {
	let routeLine = 'Chuyến #' + escapeHtml(booking.tripId);
	let timeLine = '';
	if (trip !== null) {
		routeLine = escapeHtml(trip.origin) + ' → ' + escapeHtml(trip.destination);
		timeLine = timeOf(trip.departureTime) + ' · ' + formatDateLong(trip.departureTime) + ' · ' + escapeHtml(trip.operatorName);
	}
	const seats = booking.seats && booking.seats.length > 0 ? 'Ghế ' + escapeHtml(booking.seats.join(', ')) : booking.quantity + ' vé';

	let actions = '<a class="button secondary small" href="#/bookings/' + encodeURIComponent(booking.id) + '">Chi tiết</a>';
	if (booking.status === 'PAYMENT_HOLDING') {
		actions = '<a class="button small" href="#/bookings/' + encodeURIComponent(booking.id) + '/payment">Thanh toán</a>' + actions;
	}
	if (canCancel(booking, trip)) {
		actions += '<button class="button danger small" data-cancel="' + escapeHtml(booking.id) + '">Huỷ</button>';
	}

	return '<div class="booking-item">'
		+ '<div class="stack-small">'
		+ '<div class="row"><span class="booking-route">' + routeLine + '</span>' + badge(BOOKING_STATUS, booking.status) + '</div>'
		+ '<div class="muted small">' + timeLine + '</div>'
		+ '<div class="small"><span class="mono">' + escapeHtml(booking.bookingCode) + '</span> · ' + seats + ' · <strong>' + formatMoney(booking.totalAmount) + '</strong></div>'
		+ '</div>'
		+ '<div class="booking-actions">' + actions + '</div>'
		+ '</div>';
}

export async function bookingDetailPage(context) {
	render('<div class="container page">' + loadingMarkup('Đang tải vé...') + '</div>');
	const booking = await api('GET', '/bookings/' + encodeURIComponent(context.params.bookingId));
	const trip = (await loadTripsByIds([booking.tripId]))[booking.tripId];
	if (isStale(context.version)) {
		return;
	}

	let actions = '<a class="button secondary" href="' + (session.isAdmin() ? '#/admin/bookings' : '#/bookings') + '">Quay lại</a>';
	if (booking.status === 'PAYMENT_HOLDING' && session.isCustomer()) {
		actions += '<a class="button" href="#/bookings/' + encodeURIComponent(booking.id) + '/payment">Thanh toán</a>';
	}
	if (booking.status === 'CONFIRMED') {
		actions += '<button class="button secondary" id="print-ticket">In vé</button>';
	}
	if (canCancel(booking, trip)) {
		actions += '<button class="button danger" id="cancel-booking">' + (booking.status === 'CONFIRMED' ? 'Huỷ vé' : 'Huỷ giữ chỗ') + '</button>';
	}

	render('<div class="container page payment-layout">'
		+ '<div class="page-head no-print"><h1>Chi tiết vé</h1></div>'
		+ '<div class="stack">' + ticketMarkup(booking, trip)
		+ '<div class="row no-print">' + actions + '</div></div></div>');

	const printButton = document.getElementById('print-ticket');
	if (printButton !== null) {
		printButton.addEventListener('click', () => window.print());
	}
	const cancelButton = document.getElementById('cancel-booking');
	if (cancelButton !== null) {
		cancelButton.addEventListener('click', async () => {
			try {
				if (await cancelBooking(booking)) {
					bookingDetailPage(context);
				}
			} catch (error) {
				toast(error.message, 'error');
			}
		});
	}
}

// ---------- Account ----------

export async function accountPage(context) {
	render('<div class="container page">' + loadingMarkup() + '</div>');
	const user = await api('GET', '/users/me');
	if (isStale(context.version)) {
		return;
	}
	session.updateUser(user);

	render('<div class="container page" style="max-width:760px">'
		+ '<div class="page-head"><div><h1>Tài khoản</h1><p class="muted">Quản lý thông tin cá nhân của bạn.</p></div></div>'
		+ '<div class="stack">'
		+ '<div class="card"><div class="card-body row">'
		+ '<span class="avatar" style="width:52px;height:52px;font-size:20px">' + escapeHtml(initials(user.fullName)) + '</span>'
		+ '<div class="stack-small" style="gap:2px"><strong style="font-size:17px">' + escapeHtml(user.fullName) + '</strong>'
		+ '<span class="muted">' + escapeHtml(user.email) + '</span><span class="faint small">Mã tài khoản: <span class="mono">' + escapeHtml(user.id) + '</span></span></div><span class="spacer"></span>'
		+ '<span class="badge info">' + escapeHtml(ROLES[user.role] || user.role) + '</span>'
		+ (user.emailVerified ? '<span class="badge success">Đã xác minh email</span>' : '<span class="badge warning">Chưa xác minh email</span>')
		+ '</div></div>'
		+ '<div class="card"><div class="card-head"><h2>Thông tin cá nhân</h2></div><div class="card-body">'
		+ '<form id="profile-form" class="form-grid">'
		+ '<label class="field"><span>Họ và tên</span><input name="fullName" required maxlength="100" value="' + escapeHtml(user.fullName) + '"></label>'
		+ '<label class="field"><span>Số điện thoại</span><input name="phone" type="tel" required pattern="0[0-9]{9,10}" value="' + escapeHtml(user.phone) + '"></label>'
		+ '<label class="field full"><span>Email</span><input value="' + escapeHtml(user.email) + '" disabled><span class="hint">Email dùng để đăng nhập và không thể thay đổi.</span></label>'
		+ '<div class="form-error full"></div>'
		+ '<div class="full"><button type="submit" class="button">Lưu thay đổi</button></div>'
		+ '</form></div></div>'
		+ '</div></div>');

	handleSubmit(document.getElementById('profile-form'), async (values) => {
		const updated = await api('PUT', '/users/me', { fullName: values.fullName.trim(), phone: values.phone.trim() });
		session.updateUser(updated);
		toast('Đã lưu thông tin tài khoản.', 'success');
	});
}

// ---------- Authentication ----------

function safeNextPath(next) {
	// Only in-app paths, never an absolute URL.
	if (next && next.startsWith('/') && !next.startsWith('//')) {
		return next;
	}
	return null;
}

export function loginPage(context) {
	const email = context.query.get('email') || '';
	const next = safeNextPath(context.query.get('next'));
	render('<div class="container"><div class="auth-wrap"><div class="card auth-card">'
		+ '<h1>Đăng nhập</h1><p class="muted" style="margin-bottom:20px">Đăng nhập để đặt vé và quản lý chuyến đi.</p>'
		+ '<form id="login-form" class="stack">'
		+ '<label class="field"><span>Email</span><input name="email" type="email" autocomplete="email" required value="' + escapeHtml(email) + '"></label>'
		+ '<label class="field"><span>Mật khẩu</span><input name="password" type="password" autocomplete="current-password" required></label>'
		+ '<div class="form-error"></div>'
		+ '<button type="submit" class="button large block">Đăng nhập</button>'
		+ '</form>'
		+ '<p class="auth-switch">Chưa có tài khoản? <a href="#/register">Đăng ký</a> · <a href="#/verify">Xác minh email</a></p>'
		+ '</div></div></div>');

	handleSubmit(document.getElementById('login-form'), async (values) => {
		let result;
		try {
			result = await api('POST', '/auth/login', { email: values.email.trim(), password: values.password });
		} catch (error) {
			if (error instanceof ApiError && error.status === 401) {
				throw new Error('Email hoặc mật khẩu không đúng, hoặc tài khoản chưa xác minh email.');
			}
			throw error;
		}
		session.start(result);
		toast('Xin chào, ' + result.user.fullName + '!', 'success');
		if (next !== null) {
			navigate(next);
		} else if (session.isAdmin()) {
			navigate('/admin');
		} else {
			navigate('/');
		}
	});
}

export function registerPage() {
	render('<div class="container"><div class="auth-wrap"><div class="card auth-card">'
		+ '<h1>Tạo tài khoản</h1><p class="muted" style="margin-bottom:20px">Chúng tôi sẽ gửi mã xác minh tới email của bạn.</p>'
		+ '<form id="register-form" class="stack">'
		+ '<label class="field"><span>Họ và tên</span><input name="fullName" autocomplete="name" required maxlength="100"></label>'
		+ '<label class="field"><span>Email</span><input name="email" type="email" autocomplete="email" required></label>'
		+ '<label class="field"><span>Số điện thoại</span><input name="phone" type="tel" autocomplete="tel" required pattern="0[0-9]{9,10}" placeholder="0901234567"></label>'
		+ '<label class="field"><span>Mật khẩu</span><input name="password" type="password" autocomplete="new-password" required minlength="8" maxlength="128"><span class="hint">Từ 8 đến 128 ký tự.</span></label>'
		+ '<label class="field"><span>Nhập lại mật khẩu</span><input name="confirmPassword" type="password" autocomplete="new-password" required></label>'
		+ '<div class="form-error"></div>'
		+ '<button type="submit" class="button large block">Đăng ký</button>'
		+ '</form>'
		+ '<p class="auth-switch">Đã có tài khoản? <a href="#/login">Đăng nhập</a></p>'
		+ '</div></div></div>');

	handleSubmit(document.getElementById('register-form'), async (values) => {
		if (values.password !== values.confirmPassword) {
			throw new Error('Mật khẩu nhập lại không khớp.');
		}
		const email = values.email.trim();
		await api('POST', '/auth/register', {
			fullName: values.fullName.trim(),
			email: email,
			phone: values.phone.trim(),
			password: values.password,
		});
		toast('Đã gửi mã xác minh tới ' + email + '.', 'success');
		navigate('/verify?email=' + encodeURIComponent(email));
	});
}

export function verifyPage(context) {
	const email = context.query.get('email') || '';
	render('<div class="container"><div class="auth-wrap"><div class="card auth-card">'
		+ '<h1>Xác minh email</h1><p class="muted" style="margin-bottom:20px">Nhập mã gồm 6 chữ số đã gửi tới email của bạn.</p>'
		+ '<form id="verify-form" class="stack">'
		+ '<label class="field"><span>Email</span><input name="email" type="email" autocomplete="email" required value="' + escapeHtml(email) + '"></label>'
		+ '<label class="field"><span>Mã xác minh</span><input name="code" class="code-input" inputmode="numeric" autocomplete="one-time-code" required pattern="[0-9]{6}" maxlength="6"></label>'
		+ '<div class="form-error"></div>'
		+ '<button type="submit" class="button large block">Xác minh</button>'
		+ '</form>'
		+ '<p class="auth-switch">Không nhận được mã? <button class="button ghost small" id="resend-code">Gửi lại mã</button></p>'
		+ '</div></div></div>');

	const form = document.getElementById('verify-form');
	handleSubmit(form, async (values) => {
		await api('POST', '/auth/verify-email', { email: values.email.trim(), code: values.code.trim() });
		toast('Xác minh thành công. Bạn có thể đăng nhập.', 'success');
		navigate('/login?email=' + encodeURIComponent(values.email.trim()));
	});

	const resendButton = document.getElementById('resend-code');
	resendButton.addEventListener('click', async () => {
		const emailValue = form.elements.email.value.trim();
		if (emailValue === '') {
			toast('Nhập email trước khi gửi lại mã.', 'error');
			return;
		}
		resendButton.disabled = true;
		try {
			await api('POST', '/auth/resend-verification', { email: emailValue });
			toast('Nếu email cần xác minh, mã mới đã được gửi.', 'success');
		} catch (error) {
			toast(error.message, 'error');
		}
		// The server allows one resend per minute.
		let secondsLeft = 60;
		const tick = setInterval(() => {
			secondsLeft -= 1;
			if (!resendButton.isConnected || secondsLeft <= 0) {
				clearInterval(tick);
				resendButton.disabled = false;
				resendButton.textContent = 'Gửi lại mã';
				return;
			}
			resendButton.textContent = 'Gửi lại sau ' + secondsLeft + 's';
		}, 1000);
	});
}
