// Assisted by: Claude Opus 5.5 via Claude Code
//
// Shared pieces: session, API client, formatting, DOM helpers, dialogs, toasts and the hash router.
// Every value coming from the API goes through escapeHtml before it is put into markup.

const SESSION_KEY = 'busbooking.session';
const PAYMENT_LINKS_KEY = 'busbooking.paymentLinks';

// ---------- Session ----------

function loadSession() {
	let stored = null;
	try {
		stored = JSON.parse(localStorage.getItem(SESSION_KEY));
	} catch (e) {
		stored = null;
	}
	if (stored === null || typeof stored.token !== 'string' || stored.expiresAt <= Date.now()) {
		localStorage.removeItem(SESSION_KEY);
		return null;
	}
	return stored;
}

let currentSession = loadSession();
const sessionListeners = [];

export const session = {
	get user() {
		return currentSession === null ? null : currentSession.user;
	},
	get token() {
		return currentSession === null ? null : currentSession.token;
	},
	isLoggedIn() {
		return currentSession !== null;
	},
	isCustomer() {
		return currentSession !== null && currentSession.user.role === 'USER';
	},
	isAdmin() {
		return currentSession !== null && (currentSession.user.role === 'ADMIN' || currentSession.user.role === 'SUPER_ADMIN');
	},
	isSuperAdmin() {
		return currentSession !== null && currentSession.user.role === 'SUPER_ADMIN';
	},
	start(loginResponse) {
		currentSession = {
			token: loginResponse.token,
			expiresAt: Date.now() + loginResponse.expiresIn * 1000,
			user: loginResponse.user,
		};
		localStorage.setItem(SESSION_KEY, JSON.stringify(currentSession));
		notifySessionListeners();
	},
	updateUser(user) {
		if (currentSession === null) {
			return;
		}
		currentSession.user = user;
		localStorage.setItem(SESSION_KEY, JSON.stringify(currentSession));
		notifySessionListeners();
	},
	end() {
		currentSession = null;
		localStorage.removeItem(SESSION_KEY);
		notifySessionListeners();
	},
	onChange(listener) {
		sessionListeners.push(listener);
	},
};

function notifySessionListeners() {
	for (const listener of sessionListeners) {
		listener();
	}
}

// Another tab logging in or out updates this one too.
window.addEventListener('storage', (event) => {
	if (event.key === SESSION_KEY) {
		currentSession = loadSession();
		notifySessionListeners();
	}
});

// ---------- Payment links ----------
// The payment URL is only returned when the hold is created, so it is kept per booking for this browser.

export function rememberPaymentLink(bookingId, paymentUrl) {
	const links = readPaymentLinks();
	links[bookingId] = paymentUrl;
	sessionStorage.setItem(PAYMENT_LINKS_KEY, JSON.stringify(links));
}

export function paymentLinkFor(bookingId) {
	const links = readPaymentLinks();
	return links[bookingId] || null;
}

function readPaymentLinks() {
	try {
		const links = JSON.parse(sessionStorage.getItem(PAYMENT_LINKS_KEY));
		return links !== null && typeof links === 'object' ? links : {};
	} catch (e) {
		return {};
	}
}

// ---------- API client ----------

export class ApiError extends Error {
	constructor(message, status, code) {
		super(message);
		this.status = status;
		this.code = code;
	}
}

// Vietnamese text for the error codes a user can hit; anything else falls back to the server message.
const ERROR_MESSAGES = {
	INSUFFICIENT_SEATS: 'Không còn đủ chỗ trống cho yêu cầu này. Vui lòng chọn lại.',
	RATE_LIMITED: 'Bạn thao tác quá nhanh. Vui lòng đợi một chút rồi thử lại.',
	EMAIL_ALREADY_EXISTS: 'Email này đã được dùng cho một tài khoản khác.',
	INVALID_VERIFICATION_CODE: 'Mã xác minh không đúng hoặc đã hết hạn.',
	FORBIDDEN: 'Bạn không có quyền thực hiện thao tác này.',
	NOT_FOUND: 'Không tìm thấy dữ liệu yêu cầu.',
	TRIP_CONFLICT: 'Xe đã có chuyến khác trùng thời gian.',
	TRIP_SALES_CLOSED: 'Chuyến đã ngừng nhận đặt vé và huỷ vé vì sắp khởi hành.',
	UNAVAILABLE: 'Hệ thống đang bận. Vui lòng thử lại sau.',
	INTERNAL_ERROR: 'Đã có lỗi xảy ra phía máy chủ. Vui lòng thử lại.',
};

export async function api(method, path, body) {
	const result = await apiPaged(method, path, body);
	return result.data;
}

export async function apiPaged(method, path, body) {
	const headers = {};
	if (session.token !== null) {
		headers['Authorization'] = 'Bearer ' + session.token;
	}
	const options = { method: method, headers: headers };
	if (body !== undefined) {
		headers['Content-Type'] = 'application/json';
		options.body = JSON.stringify(body);
	}

	let response;
	try {
		response = await fetch('/api' + path, options);
	} catch (e) {
		throw new ApiError('Không kết nối được tới máy chủ. Kiểm tra kết nối mạng và thử lại.', 0, 'NETWORK');
	}

	if (response.status === 204) {
		return { data: null, totalItems: 0 };
	}
	const text = await response.text();
	let data = null;
	if (text !== '') {
		try {
			data = JSON.parse(text);
		} catch (e) {
			data = null;
		}
	}
	if (response.ok) {
		const headerVal = response.headers.get('X-Total-Items');
		const parsedTotal = headerVal !== null ? Number(headerVal) : NaN;
		const totalItems = Number.isFinite(parsedTotal) ? parsedTotal : (Array.isArray(data) ? data.length : 0);
		return { data: data, totalItems: totalItems };
	}

	const code = data !== null && data.error ? data.error : 'HTTP_' + response.status;
	// An expired or revoked token: drop the session and send the user to log in again.
	if (response.status === 401 && session.isLoggedIn() && !path.startsWith('/auth/')) {
		session.end();
		toast('Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.', 'error');
		navigate('/login?next=' + encodeURIComponent(currentPath()));
		throw new ApiError('Phiên đăng nhập đã hết hạn.', 401, code);
	}
	let message = ERROR_MESSAGES[code];
	if (message === undefined) {
		message = data !== null && data.message ? data.message : 'Yêu cầu thất bại (mã ' + response.status + ').';
	}
	throw new ApiError(message, response.status, code);
}

// ---------- Formatting ----------
// API times are Vietnam local "yyyy-MM-ddTHH:mm:ss" strings, so they are read as text, not converted.

const WEEKDAYS = ['CN', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7'];
const WEEKDAYS_LONG = ['Chủ nhật', 'Thứ hai', 'Thứ ba', 'Thứ tư', 'Thứ năm', 'Thứ sáu', 'Thứ bảy'];

export function escapeHtml(value) {
	if (value === null || value === undefined) {
		return '';
	}
	return String(value)
		.replace(/&/g, '&amp;')
		.replace(/</g, '&lt;')
		.replace(/>/g, '&gt;')
		.replace(/"/g, '&quot;')
		.replace(/'/g, '&#39;');
}

export function formatMoney(amount) {
	return Number(amount).toLocaleString('vi-VN') + ' ₫';
}

export function timeOf(dateTime) {
	return dateTime ? dateTime.slice(11, 16) : '';
}

export function datePartOf(dateTime) {
	return dateTime ? dateTime.slice(0, 10) : '';
}

// "2026-12-14" -> Date at noon UTC, so weekday math never crosses a day boundary.
function dateFromIso(isoDate) {
	return new Date(isoDate + 'T12:00:00Z');
}

export function formatDate(isoDate) {
	if (!isoDate) {
		return '';
	}
	const parts = isoDate.slice(0, 10).split('-');
	return parts[2] + '/' + parts[1] + '/' + parts[0];
}

export function formatDateLong(isoDate) {
	if (!isoDate) {
		return '';
	}
	const weekday = WEEKDAYS_LONG[dateFromIso(isoDate.slice(0, 10)).getUTCDay()];
	return weekday + ', ' + formatDate(isoDate);
}

export function weekdayShort(isoDate) {
	return WEEKDAYS[dateFromIso(isoDate).getUTCDay()];
}

export function formatDateTime(dateTime) {
	if (!dateTime) {
		return '';
	}
	return timeOf(dateTime) + ' ' + formatDate(dateTime);
}

export function minutesBetween(start, end) {
	const startMs = Date.parse(start + 'Z');
	const endMs = Date.parse(end + 'Z');
	return Math.round((endMs - startMs) / 60000);
}

export function formatDuration(totalMinutes) {
	const hours = Math.floor(totalMinutes / 60);
	const minutes = totalMinutes % 60;
	if (hours === 0) {
		return minutes + ' phút';
	}
	if (minutes === 0) {
		return hours + ' giờ';
	}
	return hours + ' giờ ' + minutes + ' phút';
}

// Today's date in Vietnam (UTC+7), as "yyyy-MM-dd".
export function todayInVietnam() {
	return new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
}

export function addDays(isoDate, days) {
	const date = dateFromIso(isoDate);
	date.setUTCDate(date.getUTCDate() + days);
	return date.toISOString().slice(0, 10);
}

// Current Vietnam local time as epoch-like milliseconds comparable with Date.parse(localString + 'Z').
export function nowInVietnamMs() {
	return Date.now() + 7 * 3600000;
}

export function initials(fullName) {
	const words = String(fullName || '').trim().split(/\s+/);
	if (words.length === 0 || words[0] === '') {
		return '?';
	}
	const last = words[words.length - 1];
	return last.charAt(0).toUpperCase();
}

// ---------- Labels ----------

export const BOOKING_STATUS = {
	PAYMENT_HOLDING: { label: 'Chờ thanh toán', tone: 'warning' },
	CONFIRMED: { label: 'Đã xác nhận', tone: 'success' },
	ABANDONED_PAYMENT: { label: 'Hết hạn giữ chỗ', tone: '' },
	CANCELLED: { label: 'Đã huỷ', tone: 'danger' },
};

export const TRIP_STATUS = {
	SCHEDULED: { label: 'Sắp khởi hành', tone: 'info' },
	IN_PROGRESS: { label: 'Đang chạy', tone: 'warning' },
	COMPLETED: { label: 'Hoàn thành', tone: 'success' },
	CANCELLED: { label: 'Đã huỷ', tone: 'danger' },
};

export const ACTIVE_STATUS = {
	ACTIVE: { label: 'Hoạt động', tone: 'success' },
	INACTIVE: { label: 'Ngừng hoạt động', tone: '' },
};

export const VEHICLE_STATUS = {
	ACTIVE: { label: 'Hoạt động', tone: 'success' },
	INACTIVE: { label: 'Ngừng hoạt động', tone: '' },
	MAINTENANCE: { label: 'Bảo trì', tone: 'warning' },
};

export const SEATS_TYPE = {
	OPEN_SEATING: 'Không chọn chỗ',
	ASSIGNED_SEATING: 'Chọn chỗ ngồi',
};

export const ROLES = {
	USER: 'Khách hàng',
	ADMIN: 'Quản trị viên',
	SUPER_ADMIN: 'Quản trị cấp cao',
};

export function badge(statusMap, value) {
	const entry = statusMap[value];
	if (entry === undefined) {
		return '<span class="badge">' + escapeHtml(value) + '</span>';
	}
	return '<span class="badge ' + entry.tone + '">' + escapeHtml(entry.label) + '</span>';
}

// ---------- Icons (inline SVG, stroke-based) ----------

const ICON_PATHS = {
	bus: '<rect x="4" y="3" width="16" height="15" rx="2"/><path d="M4 11h16M8 21v-3M16 21v-3"/><circle cx="8" cy="15" r="0.5"/><circle cx="16" cy="15" r="0.5"/>',
	seat: '<path d="M6 19v-7a3 3 0 0 1 3-3h6a3 3 0 0 1 3 3v7M4 19h16M8 9V5a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v4"/>',
	clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
	pin: '<path d="M12 21s-7-6.2-7-11a7 7 0 0 1 14 0c0 4.8-7 11-7 11z"/><circle cx="12" cy="10" r="2.5"/>',
	swap: '<path d="M7 7h11l-3-3M17 17H6l3 3"/>',
	shield: '<path d="M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6z"/><path d="M9 12l2 2 4-4"/>',
	card: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M3 10h18M7 15h4"/>',
	ticket: '<path d="M4 7a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v3a2 2 0 0 0 0 4v3a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-3a2 2 0 0 0 0-4z"/><path d="M14 5v14" stroke-dasharray="2 2"/>',
	check: '<path d="M5 12l5 5 9-10"/>',
	cross: '<path d="M6 6l12 12M18 6L6 18"/>',
	hourglass: '<path d="M7 3h10M7 21h10M8 3c0 5 8 5 8 9s-8 4-8 9M16 3c0 5-8 5-8 9"/>',
	search: '<circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4"/>',
	route: '<circle cx="6" cy="18" r="2"/><circle cx="18" cy="6" r="2"/><path d="M8 18h7a3 3 0 0 0 0-6H9a3 3 0 0 1 0-6h7"/>',
	building: '<path d="M4 21V5a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v16M16 9h2a2 2 0 0 1 2 2v10M3 21h18M8 7h4M8 11h4M8 15h4"/>',
	users: '<circle cx="9" cy="8" r="3.5"/><path d="M3 20c0-3.3 2.7-6 6-6s6 2.7 6 6M16 4.5a3.5 3.5 0 0 1 0 7M21 20c0-2.6-1.6-4.8-4-5.6"/>',
	grid: '<rect x="4" y="4" width="7" height="7" rx="1"/><rect x="13" y="4" width="7" height="7" rx="1"/><rect x="4" y="13" width="7" height="7" rx="1"/><rect x="13" y="13" width="7" height="7" rx="1"/>',
	calendar: '<rect x="4" y="5" width="16" height="16" rx="2"/><path d="M4 10h16M9 3v4M15 3v4"/>',
};

export function icon(name) {
	return '<svg viewBox="0 0 24 24" fill="none" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + ICON_PATHS[name] + '</svg>';
}

// ---------- DOM helpers ----------

export const appRoot = document.getElementById('app');

export function render(markup) {
	appRoot.innerHTML = markup;
}

export function loadingMarkup(text) {
	return '<div class="loading"><span class="spinner"></span>' + escapeHtml(text || 'Đang tải...') + '</div>';
}

export function emptyState(iconName, title, text, actionMarkup) {
	return '<div class="empty-state">' + icon(iconName)
		+ '<h3>' + escapeHtml(title) + '</h3>'
		+ '<p>' + escapeHtml(text) + '</p>'
		+ (actionMarkup ? '<div style="margin-top:16px">' + actionMarkup + '</div>' : '')
		+ '</div>';
}

export function parsePageParam(raw) {
	const parsed = Number.parseInt(raw, 10);
	return Number.isFinite(parsed) && parsed >= 0 ? parsed : 0;
}

export function paginationMarkup(pageIndex, pageSize, totalItems) {
	const totalPages = Math.max(1, Math.ceil(totalItems / pageSize));
	if (totalPages <= 1) {
		return '';
	}
	const current = Math.min(Math.max(0, pageIndex), totalPages - 1);
	const pages = new Set([0, totalPages - 1]);
	for (let p = Math.max(0, current - 1); p <= Math.min(totalPages - 1, current + 1); ++p) {
		pages.add(p);
	}
	const sorted = Array.from(pages).sort((a, b) => a - b);

	let buttons = '<button type="button" class="button ghost small" data-page="' + (current - 1) + '"'
		+ (current === 0 ? ' disabled' : '') + '>Trước</button>';
	let prev = -1;
	for (const p of sorted) {
		if (prev !== -1 && p - prev > 1) {
			buttons += '<span class="pagination-ellipsis">…</span>';
		}
		buttons += '<button type="button" class="button ' + (p === current ? 'secondary' : 'ghost') + ' small'
			+ (p === current ? ' active' : '') + '" data-page="' + p + '"'
			+ (p === current ? ' aria-current="page"' : '') + '>' + (p + 1) + '</button>';
		prev = p;
	}
	buttons += '<button type="button" class="button ghost small" data-page="' + (current + 1) + '"'
		+ (current >= totalPages - 1 ? ' disabled' : '') + '>Sau</button>';

	return '<div class="pagination">'
		+ '<span class="muted small">Trang ' + (current + 1) + ' / ' + totalPages + ' (' + totalItems + ' kết quả)</span>'
		+ '<div class="pagination-pages">' + buttons + '</div>'
		+ '</div>';
}

export function bindPagination(container, onPageChange) {
	for (const button of container.querySelectorAll('.pagination [data-page]')) {
		button.addEventListener('click', () => {
			if (button.disabled) {
				return;
			}
			const nextPage = Number.parseInt(button.dataset.page, 10);
			if (Number.isFinite(nextPage) && nextPage >= 0) {
				onPageChange(nextPage);
			}
		});
	}
}

export function optionList(items, selectedValue, placeholder) {
	let markup = placeholder !== undefined ? '<option value="">' + escapeHtml(placeholder) + '</option>' : '';
	for (const item of items) {
		const selected = String(item.value) === String(selectedValue) ? ' selected' : '';
		markup += '<option value="' + escapeHtml(item.value) + '"' + selected + '>' + escapeHtml(item.label) + '</option>';
	}
	return markup;
}

// Runs an async submit handler: one submit at a time, errors shown in the form's .form-error.
export function handleSubmit(form, handler) {
	form.addEventListener('submit', async (event) => {
		event.preventDefault();
		const submitButton = form.querySelector('[type="submit"]');
		const errorBox = form.querySelector('.form-error');
		const originalLabel = submitButton ? submitButton.textContent : '';
		if (submitButton) {
			submitButton.disabled = true;
			submitButton.textContent = 'Đang xử lý...';
		}
		if (errorBox) {
			errorBox.textContent = '';
		}
		try {
			await handler(Object.fromEntries(new FormData(form)));
		} catch (error) {
			if (errorBox) {
				errorBox.textContent = error.message;
			} else {
				toast(error.message, 'error');
			}
		}
		if (submitButton && submitButton.isConnected) {
			submitButton.disabled = false;
			submitButton.textContent = originalLabel;
		}
	});
}

// ---------- Toasts ----------

export function toast(message, kind) {
	const stack = document.getElementById('toast-stack');
	const element = document.createElement('div');
	element.className = 'toast' + (kind ? ' ' + kind : '');
	element.textContent = message;
	stack.appendChild(element);
	setTimeout(() => element.remove(), 4500);
}

// ---------- Dialogs ----------

// Opens a form dialog. onSubmit receives the form values; returning normally closes the dialog,
// throwing keeps it open and shows the message.
export function openFormDialog(options) {
	const dialog = document.createElement('dialog');
	if (options.narrow) {
		dialog.className = 'narrow';
	}
	dialog.innerHTML = '<form method="dialog" novalidate>'
		+ '<div class="dialog-head"><h2>' + escapeHtml(options.title) + '</h2>'
		+ '<button type="button" class="dialog-close" aria-label="Đóng">&times;</button></div>'
		+ '<div class="dialog-body">' + options.body + '<div class="form-error"></div></div>'
		+ '<div class="dialog-foot">'
		+ '<button type="button" class="button secondary" data-cancel>' + escapeHtml(options.cancelLabel || 'Đóng') + '</button>'
		+ '<button type="submit" class="button' + (options.danger ? ' danger' : '') + '">' + escapeHtml(options.submitLabel || 'Lưu') + '</button>'
		+ '</div></form>';
	document.body.appendChild(dialog);
	const form = dialog.querySelector('form');

	return new Promise((resolve) => {
		let result = null;
		const close = () => dialog.close();
		dialog.querySelector('.dialog-close').addEventListener('click', close);
		dialog.querySelector('[data-cancel]').addEventListener('click', close);
		dialog.addEventListener('close', () => {
			dialog.remove();
			resolve(result);
		});
		handleSubmit(form, async (values) => {
			result = await options.onSubmit(values, form);
			if (result === undefined) {
				result = true;
			}
			close();
		});
		if (options.onOpen) {
			options.onOpen(form);
		}
		dialog.showModal();
	});
}

export async function confirmAction(title, message, confirmLabel, danger) {
	const confirmed = await openFormDialog({
		title: title,
		body: '<p>' + escapeHtml(message) + '</p>',
		submitLabel: confirmLabel,
		cancelLabel: 'Quay lại',
		danger: danger,
		narrow: true,
		onSubmit: () => true,
	});
	return confirmed === true;
}

// ---------- Router ----------
// Hash routes like "#/trips/123?x=1". Patterns use ":name" for parameters.

const routes = [];
let renderVersion = 0;
const routeListeners = [];

export function route(pattern, handler, access) {
	routes.push({ parts: pattern.split('/'), handler: handler, access: access || 'public' });
}

export function onRouteChange(listener) {
	routeListeners.push(listener);
}

export function navigate(path) {
	if ('#' + path === location.hash) {
		dispatch();
		return;
	}
	location.hash = '#' + path;
}

export function currentPath() {
	return location.hash.slice(1) || '/';
}

// True when the user has moved on since `version` started rendering; slow responses must not draw over the new page.
export function isStale(version) {
	return version !== renderVersion;
}

function matchRoute(path) {
	const pathParts = path.split('/');
	for (const candidate of routes) {
		if (candidate.parts.length !== pathParts.length) {
			continue;
		}
		const params = {};
		let matched = true;
		for (let i = 0; i < candidate.parts.length; ++i) {
			const expected = candidate.parts[i];
			if (expected.startsWith(':')) {
				params[expected.slice(1)] = decodeURIComponent(pathParts[i]);
			} else if (expected !== pathParts[i]) {
				matched = false;
				break;
			}
		}
		if (matched) {
			return { route: candidate, params: params };
		}
	}
	return null;
}

function hasAccess(access) {
	if (access === 'public') {
		return true;
	}
	if (access === 'guest') {
		return !session.isLoggedIn();
	}
	if (access === 'loggedIn') {
		return session.isLoggedIn();
	}
	if (access === 'customer') {
		return session.isCustomer();
	}
	if (access === 'admin') {
		return session.isAdmin();
	}
	if (access === 'superAdmin') {
		return session.isSuperAdmin();
	}
	return false;
}

async function dispatch() {
	const fullPath = currentPath();
	const queryStart = fullPath.indexOf('?');
	const path = queryStart === -1 ? fullPath : fullPath.slice(0, queryStart);
	const query = new URLSearchParams(queryStart === -1 ? '' : fullPath.slice(queryStart + 1));
	renderVersion += 1;
	const version = renderVersion;

	for (const listener of routeListeners) {
		listener(path);
	}
	window.scrollTo(0, 0);

	const found = matchRoute(path);
	if (found === null) {
		render('<div class="container page">' + emptyState('search', 'Không tìm thấy trang', 'Đường dẫn này không tồn tại.', '<a class="button" href="#/">Về trang chủ</a>') + '</div>');
		return;
	}
	if (!hasAccess(found.route.access)) {
		if (found.route.access === 'guest') {
			navigate('/');
			return;
		}
		if (!session.isLoggedIn()) {
			navigate('/login?next=' + encodeURIComponent(fullPath));
			return;
		}
		render('<div class="container page">' + emptyState('shield', 'Không có quyền truy cập', 'Tài khoản của bạn không được phép xem trang này.', '<a class="button" href="#/">Về trang chủ</a>') + '</div>');
		return;
	}

	try {
		await found.route.handler({ params: found.params, query: query, version: version });
	} catch (error) {
		if (isStale(version)) {
			return;
		}
		if (error instanceof ApiError && error.status === 401) {
			return;
		}
		render('<div class="container page"><div class="card"><div class="card-body">'
			+ '<div class="notice danger">' + escapeHtml(error.message) + '</div>'
			+ '<div class="row" style="margin-top:16px"><button class="button secondary" id="retry">Thử lại</button><a class="button ghost" href="#/">Về trang chủ</a></div>'
			+ '</div></div></div>');
		document.getElementById('retry').addEventListener('click', dispatch);
		console.error(error);
	}
}

export function startRouter() {
	window.addEventListener('hashchange', dispatch);
	dispatch();
}
