// Assisted by: Claude Opus 5.5 via Claude Code
//
// Admin console for ADMIN and SUPER_ADMIN: dashboard, trips, routes, vehicles, operators, locations,
// bookings and role changes. Lists come back whole from the API; tables show the first MAX_ROWS rows.

import {
	api, apiPaged, session, render, isStale, handleSubmit, toast, confirmAction, openFormDialog,
	escapeHtml, formatMoney, formatDate, formatDateTime, formatDuration, timeOf, todayInVietnam, addDays,
	badge, icon, loadingMarkup, emptyState, optionList,
	paginationMarkup, bindPagination,
	BOOKING_STATUS, TRIP_STATUS, ACTIVE_STATUS, VEHICLE_STATUS, SEATS_TYPE, ROLES,
} from './core.js';

const ADMIN_BOOKINGS_PAGE_SIZE = 20;

const MAX_ROWS = 200;

const SECTIONS = [
	{ id: 'dashboard', path: '/admin', label: 'Tổng quan', icon: 'grid' },
	{ id: 'trips', path: '/admin/trips', label: 'Chuyến xe', icon: 'calendar' },
	{ id: 'bookings', path: '/admin/bookings', label: 'Đặt vé', icon: 'ticket' },
	{ id: 'routes', path: '/admin/routes', label: 'Tuyến đường', icon: 'route' },
	{ id: 'vehicles', path: '/admin/vehicles', label: 'Phương tiện', icon: 'bus' },
	{ id: 'operators', path: '/admin/operators', label: 'Nhà xe', icon: 'building' },
	{ id: 'locations', path: '/admin/locations', label: 'Địa điểm', icon: 'pin' },
	{ id: 'users', path: '/admin/users', label: 'Phân quyền', icon: 'users', superAdminOnly: true },
];

function adminLayout(activeId, title, subtitle, actionsMarkup, contentMarkup) {
	let navMarkup = '<div class="admin-nav-title">Quản trị</div>';
	for (const section of SECTIONS) {
		if (section.superAdminOnly && !session.isSuperAdmin()) {
			continue;
		}
		navMarkup += '<a href="#' + section.path + '"' + (section.id === activeId ? ' class="active"' : '') + '>' + icon(section.icon) + escapeHtml(section.label) + '</a>';
	}
	render('<div class="container wide admin-layout">'
		+ '<nav class="card admin-nav" aria-label="Quản trị">' + navMarkup + '</nav>'
		+ '<div>'
		+ '<div class="page-head"><div><h1>' + escapeHtml(title) + '</h1>' + (subtitle ? '<p class="muted">' + escapeHtml(subtitle) + '</p>' : '') + '</div>'
		+ '<div class="row">' + (actionsMarkup || '') + '</div></div>'
		+ '<div id="admin-content">' + contentMarkup + '</div>'
		+ '</div></div>');
}

function tableFooter(shown, total) {
	if (total <= shown) {
		return '<div class="table-footer">' + total + ' dòng</div>';
	}
	return '<div class="table-footer">Hiển thị ' + shown + ' / ' + total + ' dòng. Thu hẹp bộ lọc để xem phần còn lại.</div>';
}

function emptyTable(columnCount, text) {
	return '<tr><td colspan="' + columnCount + '">' + emptyState('search', 'Không có dữ liệu', text) + '</td></tr>';
}

function filterQuery(values) {
	const params = new URLSearchParams();
	for (const key of Object.keys(values)) {
		const value = String(values[key]).trim();
		if (value !== '') {
			params.set(key, value);
		}
	}
	const text = params.toString();
	return text === '' ? '' : '?' + text;
}

function statusOptions(statusMap) {
	const options = [];
	for (const key of Object.keys(statusMap)) {
		options.push({ value: key, label: statusMap[key].label });
	}
	return options;
}

// "2026-12-14T08:30:00" <-> datetime-local "2026-12-14T08:30"
function toInputDateTime(dateTime) {
	return dateTime ? dateTime.slice(0, 16) : '';
}

function fromInputDateTime(value) {
	return value.length === 16 ? value + ':00' : value;
}

function addMinutesToInput(value, minutes) {
	const date = new Date(value + ':00Z');
	date.setUTCMinutes(date.getUTCMinutes() + minutes);
	return date.toISOString().slice(0, 16);
}

function routeLabel(route) {
	return route.origin.name + ' → ' + route.destination.name;
}

function numberOrNull(value) {
	const text = String(value === undefined ? '' : value).trim();
	return text === '' ? null : Number(text);
}

// ---------- Dashboard ----------

export async function dashboardPage(context) {
	adminLayout('dashboard', 'Tổng quan', 'Tình hình hoạt động trong ngày ' + formatDate(todayInVietnam()) + '.', '', loadingMarkup());
	const today = todayInVietnam();
	const results = await Promise.all([
		api('GET', '/admin/trips?departureDate=' + today),
		api('GET', '/admin/bookings?status=PAYMENT_HOLDING'),
		api('GET', '/admin/operators?status=ACTIVE'),
		api('GET', '/admin/routes?status=ACTIVE'),
	]);
	if (isStale(context.version)) {
		return;
	}
	const trips = results[0];
	const holdings = results[1];
	const operators = results[2];
	const routes = results[3];

	let seatsSold = 0;
	for (const trip of trips) {
		seatsSold += trip.totalSeats - trip.availableSeats;
	}
	trips.sort((left, right) => left.departureTime.localeCompare(right.departureTime));

	let rows = '';
	for (const trip of trips.slice(0, MAX_ROWS)) {
		rows += '<tr><td class="strong">' + timeOf(trip.departureTime) + '</td>'
			+ '<td>' + escapeHtml(trip.origin) + ' → ' + escapeHtml(trip.destination) + '</td>'
			+ '<td>' + escapeHtml(trip.operatorName) + '</td>'
			+ '<td class="numeric">' + (trip.totalSeats - trip.availableSeats) + ' / ' + trip.totalSeats + '</td>'
			+ '<td>' + badge(TRIP_STATUS, trip.status) + (trip.status === 'SCHEDULED' && trip.salesClosed ? '<div class="muted small">Đã ngừng bán</div>' : '') + '</td></tr>';
	}
	if (rows === '') {
		rows = emptyTable(5, 'Hôm nay không có chuyến nào.');
	}

	document.getElementById('admin-content').innerHTML = '<div class="stack">'
		+ '<div class="stat-grid">'
		+ statMarkup('Chuyến hôm nay', trips.length)
		+ statMarkup('Vé đã bán hôm nay', seatsSold)
		+ statMarkup('Đơn đang chờ thanh toán', holdings.length)
		+ statMarkup('Nhà xe / tuyến hoạt động', operators.length + ' / ' + routes.length)
		+ '</div>'
		+ '<div class="card"><div class="card-head"><h2>Lịch khởi hành hôm nay</h2><a class="button secondary small" href="#/admin/trips">Quản lý chuyến</a></div>'
		+ '<div class="table-wrap"><table><thead><tr><th>Giờ đi</th><th>Tuyến</th><th>Nhà xe</th><th class="numeric">Đã bán</th><th>Trạng thái</th></tr></thead><tbody>' + rows + '</tbody></table></div>'
		+ tableFooter(Math.min(trips.length, MAX_ROWS), trips.length) + '</div>'
		+ '</div>';
}

function statMarkup(label, value) {
	return '<div class="card stat"><div class="stat-label">' + escapeHtml(label) + '</div><div class="stat-value">' + escapeHtml(value) + '</div></div>';
}

// ---------- Trips ----------

export async function tripsPage(context) {
	adminLayout('trips', 'Chuyến xe', 'Lên lịch, chỉnh sửa và huỷ chuyến.', '<button class="button" id="create-trip">+ Tạo chuyến</button>', loadingMarkup());
	const catalog = await Promise.all([api('GET', '/admin/routes'), api('GET', '/admin/vehicles')]);
	if (isStale(context.version)) {
		return;
	}
	const routes = catalog[0];
	const vehicles = catalog[1];
	const vehicleById = {};
	for (const vehicle of vehicles) {
		vehicleById[vehicle.id] = vehicle;
	}

	const routeOptions = [];
	for (const route of routes) {
		routeOptions.push({ value: route.id, label: routeLabel(route) });
	}
	routeOptions.sort((left, right) => left.label.localeCompare(right.label, 'vi'));

	const filters = {
		routeId: context.query.get('routeId') || '',
		status: context.query.get('status') || '',
		departureDate: context.query.has('departureDate') ? context.query.get('departureDate') : todayInVietnam(),
	};

	document.getElementById('admin-content').innerHTML = '<div class="card">'
		+ '<form class="toolbar" id="trip-filters">'
		+ '<label class="field grow"><span>Tuyến</span><select name="routeId">' + optionList(routeOptions, filters.routeId, 'Tất cả tuyến') + '</select></label>'
		+ '<label class="field"><span>Trạng thái</span><select name="status">' + optionList(statusOptions(TRIP_STATUS), filters.status, 'Tất cả') + '</select></label>'
		+ '<label class="field"><span>Ngày khởi hành</span><input type="date" name="departureDate" value="' + escapeHtml(filters.departureDate) + '"></label>'
		+ '<button type="submit" class="button secondary">Lọc</button>'
		+ '</form>'
		+ '<div id="trip-table">' + loadingMarkup() + '</div></div>';

	const load = async () => {
		const table = document.getElementById('trip-table');
		table.innerHTML = loadingMarkup();
		const trips = await api('GET', '/admin/trips' + filterQuery(filters));
		if (isStale(context.version)) {
			return;
		}
		trips.sort((left, right) => left.departureTime.localeCompare(right.departureTime));
		let rows = '';
		for (const trip of trips.slice(0, MAX_ROWS)) {
			const vehicle = vehicleById[trip.vehicleId];
			const editable = trip.status === 'SCHEDULED';
			rows += '<tr>'
				+ '<td class="col-wide"><div class="strong">' + escapeHtml(trip.origin) + ' → ' + escapeHtml(trip.destination) + '</div><div class="muted small">' + escapeHtml(trip.operatorName) + '</div></td>'
				+ '<td class="nowrap"><div class="strong">' + timeOf(trip.departureTime) + ' → ' + timeOf(trip.arrivalTime) + '</div><div class="muted small">' + formatDate(trip.departureTime) + '</div></td>'
				+ '<td class="nowrap"><div class="mono">' + escapeHtml(vehicle ? vehicle.licensePlate : '-') + '</div><div class="muted small">' + escapeHtml(trip.vehicleType) + '</div></td>'
				+ '<td class="numeric">' + formatMoney(trip.price) + '</td>'
				+ '<td class="numeric"><div>' + trip.availableSeats + ' / ' + trip.totalSeats + '</div><div class="muted small">' + escapeHtml(SEATS_TYPE[trip.seatsType] || trip.seatsType) + '</div></td>'
				+ '<td>' + badge(TRIP_STATUS, trip.status) + (trip.status === 'SCHEDULED' && trip.salesClosed ? '<div class="muted small">Đã ngừng bán</div>' : '') + '</td>'
				+ '<td class="actions">'
				+ '<a class="button ghost small" href="#/admin/bookings?tripId=' + encodeURIComponent(trip.id) + '">Vé</a>'
				+ (editable ? '<button class="button ghost small" data-edit="' + escapeHtml(trip.id) + '">Sửa</button><button class="button ghost small" data-cancel="' + escapeHtml(trip.id) + '" style="color:var(--danger)">Huỷ</button>' : '')
				+ '</td></tr>';
		}
		if (rows === '') {
			rows = emptyTable(7, 'Không có chuyến nào khớp bộ lọc.');
		}
		table.innerHTML = '<div class="table-wrap"><table><thead><tr><th>Tuyến</th><th>Thời gian</th><th>Xe</th><th class="numeric">Giá</th><th class="numeric">Còn / Tổng</th><th>Trạng thái</th><th></th></tr></thead><tbody>' + rows + '</tbody></table></div>'
			+ tableFooter(Math.min(trips.length, MAX_ROWS), trips.length);

		for (const button of table.querySelectorAll('[data-edit]')) {
			button.addEventListener('click', async () => {
				const trip = trips.find((candidate) => candidate.id === button.dataset.edit);
				if (await openTripDialog(routes, vehicles, trip)) {
					load();
				}
			});
		}
		for (const button of table.querySelectorAll('[data-cancel]')) {
			button.addEventListener('click', async () => {
				const trip = trips.find((candidate) => candidate.id === button.dataset.cancel);
				const confirmed = await confirmAction('Huỷ chuyến xe?',
					'Chuyến ' + trip.origin + ' → ' + trip.destination + ' lúc ' + formatDateTime(trip.departureTime) + ' sẽ bị huỷ. Các vé đã thanh toán sẽ được hoàn tiền.',
					'Huỷ chuyến', true);
				if (!confirmed) {
					return;
				}
				try {
					await api('DELETE', '/admin/trips/' + encodeURIComponent(trip.id));
					toast('Đã huỷ chuyến.', 'success');
					load();
				} catch (error) {
					toast(error.message, 'error');
				}
			});
		}
	};

	document.getElementById('trip-filters').addEventListener('submit', (event) => {
		event.preventDefault();
		Object.assign(filters, Object.fromEntries(new FormData(event.target)));
		load();
	});
	document.getElementById('create-trip').addEventListener('click', async () => {
		if (await openTripDialog(routes, vehicles, null)) {
			load();
		}
	});
	await load();
}

async function openTripDialog(routes, vehicles, trip) {
	const editing = trip !== null;
	const activeRoutes = [];
	for (const route of routes) {
		if (route.status === 'ACTIVE' || (editing && route.id === trip.routeId)) {
			activeRoutes.push({ value: route.id, label: routeLabel(route) + ' (' + formatDuration(route.estimatedDurationMinutes) + ')' });
		}
	}
	activeRoutes.sort((left, right) => left.label.localeCompare(right.label, 'vi'));
	const activeVehicles = [];
	for (const vehicle of vehicles) {
		if (vehicle.status === 'ACTIVE' || (editing && vehicle.id === trip.vehicleId)) {
			activeVehicles.push({ value: vehicle.id, label: vehicle.licensePlate + ' · ' + vehicle.vehicleType + ' · ' + vehicle.seatCapacity + ' chỗ · ' + vehicle.operator.name });
		}
	}
	const routeById = {};
	for (const route of routes) {
		routeById[route.id] = route;
	}
	const vehicleById = {};
	for (const vehicle of vehicles) {
		vehicleById[vehicle.id] = vehicle;
	}

	// Seats not for sale: the vehicle's seats minus the ones the trip sells.
	const masked = [];
	if (editing && trip.seatsType === 'ASSIGNED_SEATING' && vehicleById[trip.vehicleId]) {
		for (const seatName of vehicleById[trip.vehicleId].seatLabels) {
			if (trip.assignedSeatNames.indexOf(seatName) === -1) {
				masked.push(seatName);
			}
		}
	}

	const seatsTypeOptions = [
		{ value: 'OPEN_SEATING', label: SEATS_TYPE.OPEN_SEATING },
		{ value: 'ASSIGNED_SEATING', label: SEATS_TYPE.ASSIGNED_SEATING },
	];
	const defaultDeparture = addDays(todayInVietnam(), 1) + 'T08:00';

	const body = '<div class="form-grid">'
		+ '<label class="field full"><span>Tuyến đường</span><select name="routeId" required>' + optionList(activeRoutes, editing ? trip.routeId : '', 'Chọn tuyến') + '</select></label>'
		+ '<label class="field full"><span>Phương tiện</span><select name="vehicleId" required>' + optionList(activeVehicles, editing ? trip.vehicleId : '', 'Chọn xe') + '</select></label>'
		+ '<label class="field"><span>Khởi hành</span><input type="datetime-local" name="departureTime" required value="' + escapeHtml(editing ? toInputDateTime(trip.departureTime) : defaultDeparture) + '"></label>'
		+ '<label class="field"><span>Đến nơi</span><input type="datetime-local" name="arrivalTime" required value="' + escapeHtml(editing ? toInputDateTime(trip.arrivalTime) : '') + '"><span class="hint">Tự tính theo thời lượng tuyến nếu để trống.</span></label>'
		+ '<label class="field"><span>Giá vé (₫)</span><input type="number" name="price" min="0" step="1000" required value="' + escapeHtml(editing ? trip.price : '') + '"></label>'
		+ '<label class="field"><span>Kiểu chỗ ngồi</span><select name="seatsType">' + optionList(seatsTypeOptions, editing ? trip.seatsType : 'OPEN_SEATING') + '</select></label>'
		+ '<label class="field" data-open-only><span>Số chỗ bán</span><input type="number" name="totalSeats" min="1" value="' + escapeHtml(editing && trip.seatsType === 'OPEN_SEATING' ? trip.totalSeats : '') + '"><span class="hint">Để trống = bằng sức chứa của xe.</span></label>'
		+ (editing ? '' : '<label class="field"><span>Ngừng bán trước giờ đi (phút)</span><input type="number" name="bookingCutoffMinutes" min="10" placeholder="15"><span class="hint">Tối thiểu 10, mặc định 15.</span></label>')
		+ '<div class="field full" data-assigned-only><span class="field-label">Ghế không mở bán</span><div class="chip-picker" id="masked-seats"></div><span class="hint">Bấm vào ghế để ngừng hoặc mở bán ghế đó.</span></div>'
		+ '</div>';

	return openFormDialog({
		title: editing ? 'Sửa chuyến xe' : 'Tạo chuyến xe',
		submitLabel: editing ? 'Lưu thay đổi' : 'Tạo chuyến',
		body: body,
		onOpen: (form) => {
			const seatPicker = form.querySelector('#masked-seats');
			const drawSeatPicker = () => {
				const vehicle = vehicleById[form.elements.vehicleId.value];
				const assigned = form.elements.seatsType.value === 'ASSIGNED_SEATING';
				for (const element of form.querySelectorAll('[data-open-only]')) {
					element.classList.toggle('hidden', assigned);
				}
				for (const element of form.querySelectorAll('[data-assigned-only]')) {
					element.classList.toggle('hidden', !assigned);
				}
				if (!assigned) {
					return;
				}
				if (vehicle === undefined || vehicle.seatLabels.length === 0) {
					seatPicker.innerHTML = '<span class="muted small">Xe này chưa có sơ đồ ghế. Thêm sơ đồ ở mục Phương tiện, hoặc dùng kiểu "Không chọn chỗ".</span>';
					return;
				}
				let chips = '';
				for (const seatName of vehicle.seatLabels) {
					chips += '<button type="button" class="chip' + (masked.indexOf(seatName) !== -1 ? ' off' : '') + '" data-seat="' + escapeHtml(seatName) + '">' + escapeHtml(seatName) + '</button>';
				}
				seatPicker.innerHTML = chips;
			};
			seatPicker.addEventListener('click', (event) => {
				const chip = event.target.closest('.chip');
				if (chip === null) {
					return;
				}
				const position = masked.indexOf(chip.dataset.seat);
				if (position === -1) {
					masked.push(chip.dataset.seat);
				} else {
					masked.splice(position, 1);
				}
				chip.classList.toggle('off', position === -1);
			});
			form.elements.vehicleId.addEventListener('change', () => {
				masked.length = 0;
				drawSeatPicker();
			});
			form.elements.seatsType.addEventListener('change', drawSeatPicker);

			// Arrival follows departure + route duration until the admin types one in.
			let arrivalTouched = editing;
			form.elements.arrivalTime.addEventListener('input', () => {
				arrivalTouched = true;
			});
			const suggestArrival = () => {
				const route = routeById[form.elements.routeId.value];
				const departure = form.elements.departureTime.value;
				if (!arrivalTouched && route !== undefined && departure.length === 16) {
					form.elements.arrivalTime.value = addMinutesToInput(departure, route.estimatedDurationMinutes);
				}
			};
			form.elements.routeId.addEventListener('change', suggestArrival);
			form.elements.departureTime.addEventListener('change', suggestArrival);
			drawSeatPicker();
		},
		onSubmit: async (values) => {
			if (values.routeId === '' || values.vehicleId === '') {
				throw new Error('Chọn tuyến đường và phương tiện.');
			}
			const request = {
				routeId: values.routeId,
				vehicleId: values.vehicleId,
				departureTime: fromInputDateTime(values.departureTime),
				arrivalTime: fromInputDateTime(values.arrivalTime),
				price: numberOrNull(values.price),
				seatsType: values.seatsType,
				totalSeats: values.seatsType === 'OPEN_SEATING' ? numberOrNull(values.totalSeats) : null,
				maskedSeatNames: values.seatsType === 'ASSIGNED_SEATING' ? masked.slice() : null,
			};
			if (!editing) {
				request.bookingCutoffMinutes = numberOrNull(values.bookingCutoffMinutes);
				await api('POST', '/admin/trips', request);
				toast('Đã tạo chuyến xe.', 'success');
			} else {
				await api('PUT', '/admin/trips/' + encodeURIComponent(trip.id), request);
				toast('Đã cập nhật chuyến xe.', 'success');
			}
			return true;
		},
	});
}

// ---------- Bookings ----------

export async function bookingsAdminPage(context) {
	adminLayout('bookings', 'Đặt vé', 'Tra cứu đơn đặt vé theo khách hàng, chuyến hoặc trạng thái.', '', '');
	const filters = {
		userId: context.query.get('userId') || '',
		tripId: context.query.get('tripId') || '',
		status: context.query.has('status') ? context.query.get('status') : (context.query.get('tripId') ? '' : 'PAYMENT_HOLDING'),
	};

	document.getElementById('admin-content').innerHTML = '<div class="card">'
		+ '<form class="toolbar" id="booking-filters">'
		+ '<label class="field grow"><span>Mã khách hàng</span><input name="userId" inputmode="numeric" value="' + escapeHtml(filters.userId) + '" placeholder="ID người dùng"></label>'
		+ '<label class="field grow"><span>Mã chuyến</span><input name="tripId" inputmode="numeric" value="' + escapeHtml(filters.tripId) + '" placeholder="ID chuyến"></label>'
		+ '<label class="field"><span>Trạng thái</span><select name="status">' + optionList(statusOptions(BOOKING_STATUS), filters.status, 'Tất cả') + '</select></label>'
		+ '<button type="submit" class="button secondary">Tra cứu</button>'
		+ '</form><div id="booking-table">' + loadingMarkup() + '</div></div>';

	let page = 0;
	const load = async () => {
		const table = document.getElementById('booking-table');
		table.innerHTML = loadingMarkup();
		const query = filterQuery(Object.assign({}, filters, { page: String(page), size: String(ADMIN_BOOKINGS_PAGE_SIZE) }));
		const { data: bookings, totalItems } = await apiPaged('GET', '/admin/bookings' + query);
		if (isStale(context.version)) {
			return;
		}
		bookings.sort((left, right) => String(right.paymentStartTime || right.bookedAt).localeCompare(String(left.paymentStartTime || left.bookedAt)));
		let rows = '';
		for (const booking of bookings) {
			const seats = booking.seats && booking.seats.length > 0 ? escapeHtml(booking.seats.join(', ')) : booking.quantity + ' vé';
			const cancellable = booking.status === 'PAYMENT_HOLDING' || booking.status === 'CONFIRMED';
			rows += '<tr>'
				+ '<td class="mono strong nowrap">' + escapeHtml(booking.bookingCode) + '</td>'
				+ '<td class="nowrap"><div>' + escapeHtml(booking.passengerName) + '</div><div class="muted small">' + escapeHtml(booking.passengerPhone) + '</div></td>'
				+ '<td class="nowrap"><a class="mono" title="Lọc theo chuyến ' + escapeHtml(booking.tripId) + '" href="#/admin/bookings?tripId=' + encodeURIComponent(booking.tripId) + '">…' + escapeHtml(String(booking.tripId).slice(-6)) + '</a></td>'
				+ '<td>' + seats + '</td>'
				+ '<td class="numeric">' + formatMoney(booking.totalAmount) + '</td>'
				+ '<td class="nowrap small">' + formatDateTime(booking.bookedAt || booking.paymentStartTime) + '</td>'
				+ '<td>' + badge(BOOKING_STATUS, booking.status) + '</td>'
				+ '<td class="actions"><a class="button ghost small" href="#/bookings/' + encodeURIComponent(booking.id) + '">Xem</a>'
				+ (cancellable ? '<button class="button ghost small" style="color:var(--danger)" data-cancel="' + escapeHtml(booking.id) + '">Huỷ</button>' : '')
				+ '</td></tr>';
		}
		if (rows === '') {
			rows = emptyTable(8, 'Không có đơn nào khớp bộ lọc.');
		}
		table.innerHTML = '<div class="table-wrap"><table><thead><tr><th>Mã vé</th><th>Hành khách</th><th>Chuyến</th><th>Chỗ</th><th class="numeric">Tổng tiền</th><th>Thời gian</th><th>Trạng thái</th><th></th></tr></thead><tbody>' + rows + '</tbody></table></div>'
			+ (paginationMarkup(page, ADMIN_BOOKINGS_PAGE_SIZE, totalItems) || tableFooter(bookings.length, totalItems));
		bindPagination(table, (nextPage) => {
			page = nextPage;
			load();
		});

		for (const button of table.querySelectorAll('[data-cancel]')) {
			button.addEventListener('click', async () => {
				const booking = bookings.find((candidate) => candidate.id === button.dataset.cancel);
				const paid = booking.status === 'CONFIRMED';
				const confirmed = await confirmAction('Huỷ đơn ' + booking.bookingCode + '?',
					paid ? 'Vé đã thanh toán sẽ bị huỷ và khách được hoàn tiền.' : 'Ghế đang giữ sẽ được trả lại.', 'Huỷ đơn', true);
				if (!confirmed) {
					return;
				}
				try {
					await api('DELETE', '/bookings/' + encodeURIComponent(booking.id));
					toast('Đã huỷ đơn ' + booking.bookingCode + '.', 'success');
					load();
				} catch (error) {
					toast(error.message, 'error');
				}
			});
		}
	};

	document.getElementById('booking-filters').addEventListener('submit', (event) => {
		event.preventDefault();
		Object.assign(filters, Object.fromEntries(new FormData(event.target)));
		page = 0;
		load();
	});
	await load();
}

// ---------- Routes ----------

export async function routesPage(context) {
	adminLayout('routes', 'Tuyến đường', 'Các cặp điểm đi - điểm đến và thời lượng dự kiến.', '<button class="button" id="create-route">+ Thêm tuyến</button>', loadingMarkup());
	const locations = await api('GET', '/admin/locations');
	if (isStale(context.version)) {
		return;
	}
	const locationOptions = [];
	for (const location of locations) {
		locationOptions.push({ value: location.id, label: location.name + ' (' + location.province + ')' });
	}
	locationOptions.sort((left, right) => left.label.localeCompare(right.label, 'vi'));
	const filters = { originId: '', destinationId: '', status: '' };

	document.getElementById('admin-content').innerHTML = '<div class="card">'
		+ '<form class="toolbar" id="route-filters">'
		+ '<label class="field grow"><span>Điểm đi</span><select name="originId">' + optionList(locationOptions, '', 'Tất cả') + '</select></label>'
		+ '<label class="field grow"><span>Điểm đến</span><select name="destinationId">' + optionList(locationOptions, '', 'Tất cả') + '</select></label>'
		+ '<label class="field"><span>Trạng thái</span><select name="status">' + optionList(statusOptions(ACTIVE_STATUS), '', 'Tất cả') + '</select></label>'
		+ '<button type="submit" class="button secondary">Lọc</button>'
		+ '</form><div id="route-table">' + loadingMarkup() + '</div></div>';

	const load = async () => {
		const table = document.getElementById('route-table');
		const routes = await api('GET', '/admin/routes' + filterQuery(filters));
		if (isStale(context.version)) {
			return;
		}
		routes.sort((left, right) => routeLabel(left).localeCompare(routeLabel(right), 'vi'));
		let rows = '';
		for (const route of routes.slice(0, MAX_ROWS)) {
			rows += '<tr>'
				+ '<td><div class="strong">' + escapeHtml(route.origin.name) + '</div><div class="muted small">' + escapeHtml(route.origin.province) + '</div></td>'
				+ '<td><div class="strong">' + escapeHtml(route.destination.name) + '</div><div class="muted small">' + escapeHtml(route.destination.province) + '</div></td>'
				+ '<td>' + formatDuration(route.estimatedDurationMinutes) + '</td>'
				+ '<td>' + badge(ACTIVE_STATUS, route.status) + '</td>'
				+ '<td class="actions"><a class="button ghost small" href="#/admin/trips?routeId=' + encodeURIComponent(route.id) + '&departureDate=">Chuyến</a>'
				+ '<button class="button ghost small" data-edit="' + escapeHtml(route.id) + '">Sửa</button></td></tr>';
		}
		if (rows === '') {
			rows = emptyTable(5, 'Chưa có tuyến nào khớp bộ lọc.');
		}
		table.innerHTML = '<div class="table-wrap"><table><thead><tr><th>Điểm đi</th><th>Điểm đến</th><th>Thời lượng</th><th>Trạng thái</th><th></th></tr></thead><tbody>' + rows + '</tbody></table></div>'
			+ tableFooter(Math.min(routes.length, MAX_ROWS), routes.length);
		for (const button of table.querySelectorAll('[data-edit]')) {
			button.addEventListener('click', async () => {
				const route = routes.find((candidate) => candidate.id === button.dataset.edit);
				if (await openRouteDialog(locationOptions, route)) {
					load();
				}
			});
		}
	};

	document.getElementById('route-filters').addEventListener('submit', (event) => {
		event.preventDefault();
		Object.assign(filters, Object.fromEntries(new FormData(event.target)));
		load();
	});
	document.getElementById('create-route').addEventListener('click', async () => {
		if (await openRouteDialog(locationOptions, null)) {
			load();
		}
	});
	await load();
}

function openRouteDialog(locationOptions, route) {
	const editing = route !== null;
	return openFormDialog({
		title: editing ? 'Sửa tuyến đường' : 'Thêm tuyến đường',
		submitLabel: editing ? 'Lưu thay đổi' : 'Thêm tuyến',
		body: '<div class="form-grid">'
			+ '<label class="field"><span>Điểm đi</span><select name="originId" required>' + optionList(locationOptions, editing ? route.origin.id : '', 'Chọn điểm đi') + '</select></label>'
			+ '<label class="field"><span>Điểm đến</span><select name="destinationId" required>' + optionList(locationOptions, editing ? route.destination.id : '', 'Chọn điểm đến') + '</select></label>'
			+ '<label class="field"><span>Thời lượng dự kiến (phút)</span><input type="number" name="estimatedDurationMinutes" min="1" required value="' + escapeHtml(editing ? route.estimatedDurationMinutes : '') + '"></label>'
			+ (editing ? '<label class="field"><span>Trạng thái</span><select name="status">' + optionList(statusOptions(ACTIVE_STATUS), route.status) + '</select></label>' : '')
			+ '</div>'
			+ (editing ? '<p class="muted small">Tuyến đã có chuyến thì không đổi được điểm đi và điểm đến.</p>' : ''),
		onSubmit: async (values) => {
			const request = {
				originId: values.originId,
				destinationId: values.destinationId,
				estimatedDurationMinutes: numberOrNull(values.estimatedDurationMinutes),
			};
			if (editing) {
				request.status = values.status;
				await api('PUT', '/admin/routes/' + encodeURIComponent(route.id), request);
				toast('Đã cập nhật tuyến.', 'success');
			} else {
				await api('POST', '/admin/routes', request);
				toast('Đã thêm tuyến.', 'success');
			}
		},
	});
}

// ---------- Vehicles ----------

export async function vehiclesPage(context) {
	adminLayout('vehicles', 'Phương tiện', 'Xe của các nhà xe và sơ đồ ghế.', '<button class="button" id="create-vehicle">+ Thêm xe</button>', loadingMarkup());
	const operators = await api('GET', '/admin/operators');
	if (isStale(context.version)) {
		return;
	}
	const operatorOptions = [];
	for (const operator of operators) {
		operatorOptions.push({ value: operator.id, label: operator.name });
	}
	operatorOptions.sort((left, right) => left.label.localeCompare(right.label, 'vi'));
	const filters = { q: '', operatorId: '', status: '' };

	document.getElementById('admin-content').innerHTML = '<div class="card">'
		+ '<form class="toolbar" id="vehicle-filters">'
		+ '<label class="field grow"><span>Tìm kiếm</span><input name="q" placeholder="Biển số hoặc loại xe"></label>'
		+ '<label class="field"><span>Nhà xe</span><select name="operatorId">' + optionList(operatorOptions, '', 'Tất cả') + '</select></label>'
		+ '<label class="field"><span>Trạng thái</span><select name="status">' + optionList(statusOptions(VEHICLE_STATUS), '', 'Tất cả') + '</select></label>'
		+ '<button type="submit" class="button secondary">Lọc</button>'
		+ '</form><div id="vehicle-table">' + loadingMarkup() + '</div></div>';

	const load = async () => {
		const table = document.getElementById('vehicle-table');
		const vehicles = await api('GET', '/admin/vehicles' + filterQuery(filters));
		if (isStale(context.version)) {
			return;
		}
		let rows = '';
		for (const vehicle of vehicles.slice(0, MAX_ROWS)) {
			rows += '<tr>'
				+ '<td class="mono strong">' + escapeHtml(vehicle.licensePlate) + '</td>'
				+ '<td>' + escapeHtml(vehicle.vehicleType) + '</td>'
				+ '<td>' + escapeHtml(vehicle.operator.name) + '</td>'
				+ '<td class="numeric">' + vehicle.seatCapacity + '</td>'
				+ '<td>' + (vehicle.seatLabels.length > 0 ? vehicle.seatLabels.length + ' ghế' : '<span class="faint">Chưa có</span>') + '</td>'
				+ '<td>' + badge(VEHICLE_STATUS, vehicle.status) + '</td>'
				+ '<td class="actions"><button class="button ghost small" data-edit="' + escapeHtml(vehicle.id) + '">Sửa</button></td></tr>';
		}
		if (rows === '') {
			rows = emptyTable(7, 'Chưa có xe nào khớp bộ lọc.');
		}
		table.innerHTML = '<div class="table-wrap"><table><thead><tr><th>Biển số</th><th>Loại xe</th><th>Nhà xe</th><th class="numeric">Sức chứa</th><th>Sơ đồ ghế</th><th>Trạng thái</th><th></th></tr></thead><tbody>' + rows + '</tbody></table></div>'
			+ tableFooter(Math.min(vehicles.length, MAX_ROWS), vehicles.length);
		for (const button of table.querySelectorAll('[data-edit]')) {
			button.addEventListener('click', async () => {
				const vehicle = vehicles.find((candidate) => candidate.id === button.dataset.edit);
				if (await openVehicleDialog(operatorOptions, vehicle)) {
					load();
				}
			});
		}
	};

	document.getElementById('vehicle-filters').addEventListener('submit', (event) => {
		event.preventDefault();
		Object.assign(filters, Object.fromEntries(new FormData(event.target)));
		load();
	});
	document.getElementById('create-vehicle').addEventListener('click', async () => {
		if (await openVehicleDialog(operatorOptions, null)) {
			load();
		}
	});
	await load();
}

// "A01, A02 ..." from the generator inputs: one letter per deck, numbered from 1.
function generateSeatLabels(deckCount, seatsPerDeck) {
	const labels = [];
	for (let deck = 0; deck < deckCount; ++deck) {
		const letter = String.fromCharCode(65 + deck);
		for (let seat = 1; seat <= seatsPerDeck; ++seat) {
			labels.push(letter + String(seat).padStart(2, '0'));
		}
	}
	return labels;
}

function parseSeatLabels(text) {
	const labels = [];
	for (const part of text.split(/[\s,;]+/)) {
		if (part !== '') {
			labels.push(part);
		}
	}
	return labels;
}

function openVehicleDialog(operatorOptions, vehicle) {
	const editing = vehicle !== null;
	return openFormDialog({
		title: editing ? 'Sửa phương tiện' : 'Thêm phương tiện',
		submitLabel: editing ? 'Lưu thay đổi' : 'Thêm xe',
		body: '<div class="form-grid">'
			+ '<label class="field full"><span>Nhà xe</span><select name="operatorId" required>' + optionList(operatorOptions, editing ? vehicle.operator.id : '', 'Chọn nhà xe') + '</select></label>'
			+ '<label class="field"><span>Biển số</span><input name="licensePlate" required value="' + escapeHtml(editing ? vehicle.licensePlate : '') + '" placeholder="29B-123.45"></label>'
			+ '<label class="field"><span>Loại xe</span><input name="vehicleType" required value="' + escapeHtml(editing ? vehicle.vehicleType : '') + '" placeholder="Giường nằm 40 chỗ"></label>'
			+ '<label class="field"><span>Sức chứa</span><input type="number" name="seatCapacity" min="1" required value="' + escapeHtml(editing ? vehicle.seatCapacity : '') + '"></label>'
			+ (editing ? '<label class="field"><span>Trạng thái</span><select name="status">' + optionList(statusOptions(VEHICLE_STATUS), vehicle.status) + '</select></label>' : '<span></span>')
			+ '<div class="field full"><span class="field-label">Sơ đồ ghế</span>'
			+ '<textarea name="seatLabels" rows="4" placeholder="A01, A02, A03 ... (để trống nếu xe không chọn chỗ)">' + escapeHtml(editing ? vehicle.seatLabels.join(', ') : '') + '</textarea>'
			+ '<div class="row small"><span class="muted">Tạo nhanh:</span>'
			+ '<input type="number" id="generator-decks" min="1" max="4" value="2" style="width:70px;height:32px"><span class="muted">tầng/khu ×</span>'
			+ '<input type="number" id="generator-seats" min="1" max="60" value="20" style="width:70px;height:32px"><span class="muted">ghế</span>'
			+ '<button type="button" class="button secondary small" id="generate-seats">Tạo sơ đồ</button></div>'
			+ '<span class="hint">Tên ghế cách nhau bằng dấu phẩy. Chữ cái đầu tên ghế dùng để chia tầng/khu trên sơ đồ cho khách. Số ghế phải bằng sức chứa.</span></div>'
			+ '</div>',
		onOpen: (form) => {
			form.querySelector('#generate-seats').addEventListener('click', () => {
				const decks = Number(form.querySelector('#generator-decks').value) || 1;
				const seats = Number(form.querySelector('#generator-seats').value) || 1;
				const labels = generateSeatLabels(decks, seats);
				form.elements.seatLabels.value = labels.join(', ');
				form.elements.seatCapacity.value = labels.length;
			});
		},
		onSubmit: async (values) => {
			const labels = parseSeatLabels(values.seatLabels);
			const request = {
				operatorId: values.operatorId,
				licensePlate: values.licensePlate.trim(),
				vehicleType: values.vehicleType.trim(),
				seatCapacity: numberOrNull(values.seatCapacity),
				seatLabels: labels.length > 0 ? labels : null,
			};
			if (editing) {
				request.status = values.status;
				await api('PUT', '/admin/vehicles/' + encodeURIComponent(vehicle.id), request);
				toast('Đã cập nhật xe.', 'success');
			} else {
				await api('POST', '/admin/vehicles', request);
				toast('Đã thêm xe.', 'success');
			}
		},
	});
}

// ---------- Operators ----------

export async function operatorsPage(context) {
	adminLayout('operators', 'Nhà xe', 'Thông tin liên hệ và trạng thái hoạt động của nhà xe.', '<button class="button" id="create-operator">+ Thêm nhà xe</button>', '');
	const filters = { q: '', status: '' };
	document.getElementById('admin-content').innerHTML = '<div class="card">'
		+ '<form class="toolbar" id="operator-filters">'
		+ '<label class="field grow"><span>Tìm kiếm</span><input name="q" placeholder="Tên nhà xe"></label>'
		+ '<label class="field"><span>Trạng thái</span><select name="status">' + optionList(statusOptions(ACTIVE_STATUS), '', 'Tất cả') + '</select></label>'
		+ '<button type="submit" class="button secondary">Lọc</button>'
		+ '</form><div id="operator-table">' + loadingMarkup() + '</div></div>';

	const load = async () => {
		const table = document.getElementById('operator-table');
		const operators = await api('GET', '/admin/operators' + filterQuery(filters));
		if (isStale(context.version)) {
			return;
		}
		operators.sort((left, right) => left.name.localeCompare(right.name, 'vi'));
		let rows = '';
		for (const operator of operators.slice(0, MAX_ROWS)) {
			rows += '<tr>'
				+ '<td class="strong">' + escapeHtml(operator.name) + '</td>'
				+ '<td><div>' + escapeHtml(operator.phone) + '</div><div class="muted small">' + escapeHtml(operator.email) + '</div></td>'
				+ '<td class="small">' + escapeHtml(operator.address) + '</td>'
				+ '<td>' + badge(ACTIVE_STATUS, operator.status) + '</td>'
				+ '<td class="actions"><a class="button ghost small" href="#/admin/vehicles">Xe</a><button class="button ghost small" data-edit="' + escapeHtml(operator.id) + '">Sửa</button></td></tr>';
		}
		if (rows === '') {
			rows = emptyTable(5, 'Chưa có nhà xe nào khớp bộ lọc.');
		}
		table.innerHTML = '<div class="table-wrap"><table><thead><tr><th>Nhà xe</th><th>Liên hệ</th><th>Địa chỉ</th><th>Trạng thái</th><th></th></tr></thead><tbody>' + rows + '</tbody></table></div>'
			+ tableFooter(Math.min(operators.length, MAX_ROWS), operators.length);
		for (const button of table.querySelectorAll('[data-edit]')) {
			button.addEventListener('click', async () => {
				const operator = operators.find((candidate) => candidate.id === button.dataset.edit);
				if (await openOperatorDialog(operator)) {
					load();
				}
			});
		}
	};

	document.getElementById('operator-filters').addEventListener('submit', (event) => {
		event.preventDefault();
		Object.assign(filters, Object.fromEntries(new FormData(event.target)));
		load();
	});
	document.getElementById('create-operator').addEventListener('click', async () => {
		if (await openOperatorDialog(null)) {
			load();
		}
	});
	await load();
}

function openOperatorDialog(operator) {
	const editing = operator !== null;
	return openFormDialog({
		title: editing ? 'Sửa nhà xe' : 'Thêm nhà xe',
		submitLabel: editing ? 'Lưu thay đổi' : 'Thêm nhà xe',
		body: '<div class="form-grid">'
			+ '<label class="field full"><span>Tên nhà xe</span><input name="name" required value="' + escapeHtml(editing ? operator.name : '') + '"></label>'
			+ '<label class="field"><span>Số điện thoại</span><input name="phone" type="tel" required value="' + escapeHtml(editing ? operator.phone : '') + '"></label>'
			+ '<label class="field"><span>Email</span><input name="email" type="email" required value="' + escapeHtml(editing ? operator.email : '') + '"></label>'
			+ '<label class="field full"><span>Địa chỉ</span><input name="address" required value="' + escapeHtml(editing ? operator.address : '') + '"></label>'
			+ (editing ? '<label class="field"><span>Trạng thái</span><select name="status">' + optionList(statusOptions(ACTIVE_STATUS), operator.status) + '</select></label>' : '')
			+ '</div>',
		onSubmit: async (values) => {
			const request = { name: values.name.trim(), phone: values.phone.trim(), email: values.email.trim(), address: values.address.trim() };
			if (editing) {
				request.status = values.status;
				await api('PUT', '/admin/operators/' + encodeURIComponent(operator.id), request);
				toast('Đã cập nhật nhà xe.', 'success');
			} else {
				await api('POST', '/admin/operators', request);
				toast('Đã thêm nhà xe.', 'success');
			}
		},
	});
}

// ---------- Locations ----------

export async function locationsPage(context) {
	adminLayout('locations', 'Địa điểm', 'Bến xe và điểm đón trả khách.', '<button class="button" id="create-location">+ Thêm địa điểm</button>', '');
	const filters = { q: '' };
	document.getElementById('admin-content').innerHTML = '<div class="card">'
		+ '<form class="toolbar" id="location-filters">'
		+ '<label class="field grow"><span>Tìm kiếm</span><input name="q" placeholder="Tên địa điểm hoặc tỉnh thành"></label>'
		+ '<button type="submit" class="button secondary">Tìm</button>'
		+ '</form><div id="location-table">' + loadingMarkup() + '</div></div>';

	const load = async () => {
		const table = document.getElementById('location-table');
		const locations = await api('GET', '/admin/locations' + filterQuery(filters));
		if (isStale(context.version)) {
			return;
		}
		locations.sort((left, right) => (left.province + left.name).localeCompare(right.province + right.name, 'vi'));
		let rows = '';
		for (const location of locations.slice(0, MAX_ROWS)) {
			rows += '<tr>'
				+ '<td class="strong">' + escapeHtml(location.name) + '</td>'
				+ '<td>' + escapeHtml(location.province) + '</td>'
				+ '<td class="small muted">' + escapeHtml(location.address) + '</td>'
				+ '<td class="actions"><button class="button ghost small" data-edit="' + escapeHtml(location.id) + '">Sửa</button></td></tr>';
		}
		if (rows === '') {
			rows = emptyTable(4, 'Không có địa điểm nào khớp.');
		}
		table.innerHTML = '<div class="table-wrap"><table><thead><tr><th>Tên</th><th>Tỉnh / thành</th><th>Địa chỉ</th><th></th></tr></thead><tbody>' + rows + '</tbody></table></div>'
			+ tableFooter(Math.min(locations.length, MAX_ROWS), locations.length);
		for (const button of table.querySelectorAll('[data-edit]')) {
			button.addEventListener('click', async () => {
				const location = locations.find((candidate) => candidate.id === button.dataset.edit);
				if (await openLocationDialog(location)) {
					load();
				}
			});
		}
	};

	document.getElementById('location-filters').addEventListener('submit', (event) => {
		event.preventDefault();
		Object.assign(filters, Object.fromEntries(new FormData(event.target)));
		load();
	});
	document.getElementById('create-location').addEventListener('click', async () => {
		if (await openLocationDialog(null)) {
			load();
		}
	});
	await load();
}

function openLocationDialog(location) {
	const editing = location !== null;
	return openFormDialog({
		title: editing ? 'Sửa địa điểm' : 'Thêm địa điểm',
		submitLabel: editing ? 'Lưu thay đổi' : 'Thêm địa điểm',
		narrow: true,
		body: '<label class="field"><span>Tên địa điểm</span><input name="name" required value="' + escapeHtml(editing ? location.name : '') + '" placeholder="Bến xe Mỹ Đình"></label>'
			+ '<label class="field"><span>Tỉnh / thành</span><input name="province" required value="' + escapeHtml(editing ? location.province : '') + '" placeholder="Hà Nội"></label>'
			+ '<label class="field"><span>Địa chỉ</span><input name="address" value="' + escapeHtml(editing ? location.address : '') + '"></label>',
		onSubmit: async (values) => {
			const request = { name: values.name.trim(), province: values.province.trim(), address: values.address.trim() };
			if (editing) {
				await api('PUT', '/admin/locations/' + encodeURIComponent(location.id), request);
				toast('Đã cập nhật địa điểm.', 'success');
			} else {
				await api('POST', '/admin/locations', request);
				toast('Đã thêm địa điểm.', 'success');
			}
		},
	});
}

// ---------- Users (SUPER_ADMIN) ----------

export function usersPage() {
	const roleOptions = [
		{ value: 'USER', label: ROLES.USER },
		{ value: 'ADMIN', label: ROLES.ADMIN },
	];
	adminLayout('users', 'Phân quyền', 'Cấp hoặc thu hồi quyền quản trị.', '',
		'<div class="card" style="max-width:560px"><div class="card-body">'
		+ '<form id="role-form" class="stack">'
		+ '<label class="field"><span>Mã người dùng</span><input name="userId" inputmode="numeric" required placeholder="ID người dùng"><span class="hint">Người dùng xem mã tài khoản của mình ở trang Tài khoản.</span></label>'
		+ '<label class="field"><span>Vai trò mới</span><select name="role">' + optionList(roleOptions, 'ADMIN') + '</select></label>'
		+ '<div class="notice">Chỉ tài khoản đang hoạt động và đã xác minh email mới được cấp quyền quản trị. Không thể đổi vai trò của quản trị cấp cao.</div>'
		+ '<div class="form-error"></div>'
		+ '<div><button type="submit" class="button">Cập nhật vai trò</button></div>'
		+ '</form><div id="role-result" style="margin-top:16px"></div></div></div>');

	handleSubmit(document.getElementById('role-form'), async (values) => {
		const user = await api('PUT', '/admin/users/' + encodeURIComponent(values.userId.trim()) + '/role', { role: values.role });
		document.getElementById('role-result').innerHTML = '<div class="notice success"><strong>' + escapeHtml(user.fullName) + '</strong> (' + escapeHtml(user.email) + ') giờ là <strong>' + escapeHtml(ROLES[user.role] || user.role) + '</strong>.</div>';
		toast('Đã cập nhật vai trò.', 'success');
	});
}
