// Assisted by: Claude Opus 5.5 via Claude Code
//
// Entry point: header navigation and the route table.

import { session, route, startRouter, onRouteChange, navigate, escapeHtml, toast, initials, ROLES } from './core.js';
import {
	homePage, searchPage, tripPage, paymentPage, bookingsPage, bookingDetailPage,
	accountPage, loginPage, registerPage, verifyPage,
} from './customer.js';
import {
	dashboardPage, tripsPage, bookingsAdminPage, routesPage, vehiclesPage, operatorsPage, locationsPage, usersPage,
} from './admin.js';

// ---------- Header ----------

const navElement = document.getElementById('main-nav');
let activePath = '/';

function drawNav() {
	const linkClass = (prefix) => (activePath === prefix || (prefix !== '/' && activePath.startsWith(prefix)) ? ' class="active"' : '');
	let markup = '<a href="#/"' + linkClass('/') + '>Tìm chuyến</a>';
	if (session.isCustomer()) {
		markup += '<a href="#/bookings"' + linkClass('/bookings') + '>Vé của tôi</a>';
	}
	if (session.isAdmin()) {
		markup += '<a href="#/admin"' + linkClass('/admin') + '>Quản trị</a>';
	}
	if (!session.isLoggedIn()) {
		markup += '<a href="#/login"' + linkClass('/login') + '>Đăng nhập</a>';
		markup += '<a class="button small" href="#/register">Đăng ký</a>';
		navElement.innerHTML = markup;
		return;
	}

	const user = session.user;
	markup += '<div class="account-menu" id="account-menu">'
		+ '<button class="nav-link account-trigger" id="account-trigger" aria-haspopup="true" aria-expanded="false">'
		+ '<span class="avatar">' + escapeHtml(initials(user.fullName)) + '</span>'
		+ '<span class="nav-text">' + escapeHtml(user.fullName) + '</span></button>'
		+ '<div class="account-dropdown" role="menu">'
		+ '<div class="dropdown-head"><div class="strong">' + escapeHtml(user.fullName) + '</div><div class="muted small">' + escapeHtml(user.email) + '</div>'
		+ '<div class="small faint">' + escapeHtml(ROLES[user.role] || user.role) + '</div></div>'
		+ '<a href="#/account" role="menuitem">Tài khoản</a>'
		+ (session.isCustomer() ? '<a href="#/bookings" role="menuitem">Vé của tôi</a>' : '')
		+ (session.isAdmin() ? '<a href="#/admin" role="menuitem">Trang quản trị</a>' : '')
		+ '<button id="logout" role="menuitem">Đăng xuất</button>'
		+ '</div></div>';
	navElement.innerHTML = markup;

	const menu = document.getElementById('account-menu');
	const trigger = document.getElementById('account-trigger');
	trigger.addEventListener('click', (event) => {
		event.stopPropagation();
		const open = menu.classList.toggle('open');
		trigger.setAttribute('aria-expanded', String(open));
	});
	document.getElementById('logout').addEventListener('click', () => {
		session.end();
		toast('Đã đăng xuất.');
		navigate('/');
	});
}

document.addEventListener('click', () => {
	const menu = document.getElementById('account-menu');
	if (menu !== null) {
		menu.classList.remove('open');
	}
});

session.onChange(drawNav);
onRouteChange((path) => {
	activePath = path;
	drawNav();
	// The admin console uses the wide layout; header and footer follow it so edges line up.
	const wide = path.startsWith('/admin');
	for (const row of document.querySelectorAll('.header-row, .footer-row')) {
		row.classList.toggle('wide', wide);
	}
});

// ---------- Routes ----------

route('/', homePage);
route('/search', searchPage);
route('/trip/:tripId', tripPage);
route('/login', loginPage, 'guest');
route('/register', registerPage, 'guest');
route('/verify', verifyPage);
route('/account', accountPage, 'loggedIn');
route('/bookings', bookingsPage, 'customer');
route('/bookings/:bookingId', bookingDetailPage, 'loggedIn');
route('/bookings/:bookingId/payment', paymentPage, 'customer');

route('/admin', dashboardPage, 'admin');
route('/admin/trips', tripsPage, 'admin');
route('/admin/bookings', bookingsAdminPage, 'admin');
route('/admin/routes', routesPage, 'admin');
route('/admin/vehicles', vehiclesPage, 'admin');
route('/admin/operators', operatorsPage, 'admin');
route('/admin/locations', locationsPage, 'admin');
route('/admin/users', usersPage, 'superAdmin');

startRouter();
