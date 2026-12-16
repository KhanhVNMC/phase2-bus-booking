# Tra cứu API Bus Booking

Bản đọc trực tiếp trên GitHub của [OpenAPI](openapi.json). Mở từng mục để xem tham số, JSON mẫu và mã phản hồi. Dùng [Postman](../requests/README.md) hoặc [Swagger UI](../README.md#6-rest-api) để gửi yêu cầu đến backend đang chạy.

Các ID trong ví dụ là chuỗi minh họa. Thay bằng ID trong cơ sở dữ liệu của bạn. Thời gian dùng múi giờ Việt Nam. Các tham số có dấu * là bắt buộc.

| Nhóm | Thao tác |
|---|---|
| System | [health](#health) |
| Authentication | [register](#register), [login](#login), [authMe](#authme), [verifyEmail](#verifyemail), [resendVerification](#resendverification) |
| User Profile | [getMyProfile](#getmyprofile), [updateMyProfile](#updatemyprofile) |
| Bookings | [myBookingHistory](#mybookinghistory), [createBooking](#createbooking), [holdBooking](#holdbooking), [getBooking](#getbooking), [cancelBooking](#cancelbooking) |
| Public Catalog | [listPublicLocations](#listpubliclocations) |
| Public Trips | [searchPublicTrips](#searchpublictrips), [getPublicTrip](#getpublictrip) |
| Payments | [paymentCallback](#paymentcallback) |
| Admin Role Management | [changeUserRole](#changeuserrole) |
| Admin Bookings | [adminListBookings](#adminlistbookings) |
| Admin Trips | [adminListTrips](#adminlisttrips), [createTrip](#createtrip), [updateTrip](#updatetrip), [cancelTrip](#canceltrip) |
| Admin Locations | [adminListLocations](#adminlistlocations), [createLocation](#createlocation), [updateLocation](#updatelocation) |
| Admin Operators | [adminListOperators](#adminlistoperators), [createOperator](#createoperator), [updateOperator](#updateoperator) |
| Admin Routes | [adminListRoutes](#adminlistroutes), [createRoute](#createroute), [updateRoute](#updateroute) |
| Admin Vehicles | [adminListVehicles](#adminlistvehicles), [createVehicle](#createvehicle), [updateVehicle](#updatevehicle) |

## System

### health

`GET /api/health` · Công khai

<details>
<summary>Health check</summary>

- HTTP 200 · HealthResponse · Service is up

</details>

## Authentication

### register

`POST /api/auth/register` · Công khai

<details>
<summary>Register a USER account and issue a 6-digit email verification code</summary>

Trường bắt buộc trong body gồm `fullName`, `email`, `password`, `phone`.

```json
{
  "fullName": "Nguyễn An",
  "phone": "0912345678",
  "email": "rider@example.com",
  "password": "DemoOnly-2026!"
}
```

- HTTP 201 · UserResponse · Account created (unverified)
- Mã lỗi trong đặc tả gồm 400, 409.

</details>

### login

`POST /api/auth/login` · Công khai

<details>
<summary>Authenticate with email and password and receive an HS256 Bearer JWT</summary>

Trường bắt buộc trong body gồm `email`, `password`.

```json
{
  "email": "rider@example.com",
  "password": "DemoOnly-2026!"
}
```

- HTTP 200 · LoginResponse · Authenticated
- Mã lỗi trong đặc tả gồm 401, 403.

</details>

### authMe

`GET /api/auth/me` · Đã đăng nhập

<details>
<summary>Get current authenticated user profile</summary>

- HTTP 200 · UserResponse · Current user
- Mã lỗi trong đặc tả gồm 401.

</details>

### verifyEmail

`POST /api/auth/verify-email` · Công khai

<details>
<summary>Verify email address using 6-digit OTP</summary>

Trường bắt buộc trong body gồm `email`, `code`.

```json
{
  "email": "rider@example.com",
  "code": "012345"
}
```

- HTTP 204 · Không có body · Email verified
- Mã lỗi trong đặc tả gồm 400, 429.

</details>

### resendVerification

`POST /api/auth/resend-verification` · Công khai

<details>
<summary>Resend email verification OTP (subject to per-email cooldown)</summary>

Trường bắt buộc trong body gồm `email`.

```json
{
  "email": "rider@example.com"
}
```

- HTTP 202 · MessageResponse · Accepted
- Mã lỗi trong đặc tả gồm 400, 429.

</details>

## User Profile

### getMyProfile

`GET /api/users/me` · Đã đăng nhập

<details>
<summary>Read own profile</summary>

- HTTP 200 · UserResponse · Current user profile
- Mã lỗi trong đặc tả gồm 401.

</details>

### updateMyProfile

`PUT /api/users/me` · Đã đăng nhập

<details>
<summary>Update own fullName and Vietnamese phone number</summary>

Trường bắt buộc trong body gồm `fullName`, `phone`.

```json
{
  "fullName": "Nguyễn Minh An",
  "phone": "0912345678"
}
```

- HTTP 200 · UserResponse · Updated user profile
- Mã lỗi trong đặc tả gồm 400, 401.

</details>

## Bookings

### myBookingHistory

`GET /api/users/me/bookings` · USER

<details>
<summary>List booking history for the authenticated user</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `page` | query | integer int64 | Zero-based page index. Paging applies only when both page and size are sent |
| `size` | query | integer int64 | Items per page, 1 to 1000 |

- HTTP 200 · BookingHistoryResponse[] · Booking history ordered by booking ID descending
- Mã lỗi trong đặc tả gồm 401.

</details>

### createBooking

`POST /api/bookings` · USER

<details>
<summary>Book immediately (Phase 1 compatibility)</summary>

Trường bắt buộc trong body gồm `tripId`.

```json
{
  "tripId": "501",
  "quantity": 1
}
```

- HTTP 201 · BookingResponse · Booking created
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409, 410.

</details>

### holdBooking

`POST /api/v2/bookings` · USER

<details>
<summary>Hold seats and return a payment URL</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `instantly` | query | string | Benchmark only. When BENCHMARK_ALLOW_INSTANT_PAY is enabled, the presence of this parameter confirms the booking without a gateway. Omit it for normal payment. |

Trường bắt buộc trong body gồm `tripId`.

```json
{
  "tripId": "501",
  "quantity": 1
}
```

- HTTP 201 · BookingResponse · PAYMENT_HOLDING with paymentUrl, or CONFIRMED for instant payment
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

### getBooking

`GET /api/bookings/{bookingId}` · Chủ vé hoặc quản trị viên

<details>
<summary>Get booking details (owner or ADMIN/SUPER_ADMIN)</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `bookingId` **\*** | path | string |  |

- HTTP 200 · BookingResponse · Booking details
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404.

</details>

### cancelBooking

`DELETE /api/bookings/{bookingId}` · Chủ vé hoặc quản trị viên

<details>
<summary>Cancel a booking or abandon a hold before the trip cutoff</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `bookingId` **\*** | path | string |  |

- HTTP 200 · BookingResponse · Updated booking (ABANDONED_PAYMENT or CANCELLED)
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

## Public Catalog

### listPublicLocations

`GET /api/locations` · Công khai

<details>
<summary>List or search locations (accent- and case-insensitive)</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `q` | query | string |  |

- HTTP 200 · LocationResponse[] · Matching locations

</details>

## Public Trips

### searchPublicTrips

`GET /api/trips` · Công khai

<details>
<summary>Search trips by optional originId, destinationId, and departureDate (Asia/Ho_Chi_Minh)</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `originId` | query | string |  |
| `destinationId` | query | string |  |
| `departureDate` | query | string date | yyyy-MM-dd in Asia/Ho_Chi_Minh |
| `page` | query | integer int64 | Zero-based page index. Paging applies only when both page and size are sent |
| `size` | query | integer int64 | Items per page, 1 to 1000 |

- HTTP 200 · TripResponse[] · Matching trips ordered by departureTime
- Mã lỗi trong đặc tả gồm 400, 503.

</details>

### getPublicTrip

`GET /api/trips/{tripId}` · Công khai

<details>
<summary>Get public details of a trip</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `tripId` **\*** | path | string |  |

- HTTP 200 · TripResponse · Trip details
- Mã lỗi trong đặc tả gồm 400, 404, 503.

</details>

## Payments

### paymentCallback

`POST /api/payments/callback` · Chữ ký cổng thanh toán

<details>
<summary>Receive a signed payment or refund result from the gateway</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `X-Gateway-Signature` **\*** | header | string | Base64 of HMAC-SHA256 over the exact request body bytes. Sign on the gateway. Supply only the signature here. |

Trường bắt buộc trong body gồm `txnId`, `outcome`.

```json
{
  "txnId": "txn-123",
  "outcome": "APPROVED"
}
```

- HTTP 204 · Không có body · Result accepted or already processed
- Mã lỗi trong đặc tả gồm 400, 401, 503.

</details>

## Admin Role Management

### changeUserRole

`PUT /api/admin/users/{userId}/role` · SUPER_ADMIN

<details>
<summary>Change a user's role between USER and ADMIN (SUPER_ADMIN only)</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `userId` **\*** | path | string |  |

Trường bắt buộc trong body gồm `role`.

```json
{
  "role": "ADMIN"
}
```

- HTTP 200 · UserResponse · Updated user
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

## Admin Bookings

### adminListBookings

`GET /api/admin/bookings` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>List bookings across the system with optional filters</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `userId` | query | string |  |
| `tripId` | query | string |  |
| `status` | query | BookingStatus |  |
| `page` | query | integer int64 | Zero-based page index. Paging applies only when both page and size are sent |
| `size` | query | integer int64 | Items per page, 1 to 1000 |

- HTTP 200 · BookingResponse[] · Matching bookings
- Mã lỗi trong đặc tả gồm 400, 401, 403.

</details>

## Admin Trips

### adminListTrips

`GET /api/admin/trips` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>List trips with optional routeId, status, and departureDate filters</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `routeId` | query | string |  |
| `status` | query | TripStatus |  |
| `departureDate` | query | string date |  |

- HTTP 200 · TripResponse[] · Matching trips
- Mã lỗi trong đặc tả gồm 400, 401, 403, 503.

</details>

### createTrip

`POST /api/admin/trips` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Create a SCHEDULED trip</summary>

Trường bắt buộc trong body gồm `routeId`, `vehicleId`, `departureTime`, `arrivalTime`, `price`.

```json
{
  "routeId": "301",
  "vehicleId": "401",
  "departureTime": "2030-06-15T08:00:00",
  "arrivalTime": "2030-06-15T11:00:00",
  "price": 180000,
  "seatsType": "OPEN_SEATING",
  "totalSeats": 4,
  "bookingCutoffMinutes": 30
}
```

- HTTP 201 · TripResponse · Trip created
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

### updateTrip

`PUT /api/admin/trips/{tripId}` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Update a SCHEDULED future trip</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `tripId` **\*** | path | string |  |

Trường bắt buộc trong body gồm `routeId`, `vehicleId`, `departureTime`, `arrivalTime`, `price`.

```json
{
  "routeId": "301",
  "vehicleId": "401",
  "departureTime": "2030-06-15T08:00:00",
  "arrivalTime": "2030-06-15T11:00:00",
  "price": 180000,
  "seatsType": "OPEN_SEATING",
  "totalSeats": 4,
  "bookingCutoffMinutes": 30
}
```

- HTTP 200 · TripResponse · Trip updated
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

### cancelTrip

`DELETE /api/admin/trips/{tripId}` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Cancel a SCHEDULED or IN_PROGRESS trip, abandoning holds and refunding CONFIRMED bookings</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `tripId` **\*** | path | string |  |

- HTTP 200 · TripResponse · Trip cancelled
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

## Admin Locations

### adminListLocations

`GET /api/admin/locations` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>List or search locations</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `q` | query | string |  |

- HTTP 200 · LocationResponse[] · Locations
- Mã lỗi trong đặc tả gồm 401, 403.

</details>

### createLocation

`POST /api/admin/locations` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Create a location</summary>

Trường bắt buộc trong body gồm `name`, `province`, `address`.

```json
{
  "name": "Bến xe Mỹ Đình",
  "province": "Hà Nội",
  "address": "20 Phạm Hùng"
}
```

- HTTP 201 · LocationResponse · Location created
- Mã lỗi trong đặc tả gồm 400, 401, 403, 409.

</details>

### updateLocation

`PUT /api/admin/locations/{locationId}` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Update a location</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `locationId` **\*** | path | string |  |

Trường bắt buộc trong body gồm `name`, `province`, `address`.

```json
{
  "name": "Bến xe Mỹ Đình",
  "province": "Hà Nội",
  "address": "20 Phạm Hùng"
}
```

- HTTP 200 · LocationResponse · Location updated
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

## Admin Operators

### adminListOperators

`GET /api/admin/operators` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>List or filter bus operators</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `q` | query | string |  |
| `status` | query | ActiveStatus |  |

- HTTP 200 · OperatorResponse[] · Operators
- Mã lỗi trong đặc tả gồm 400, 401, 403.

</details>

### createOperator

`POST /api/admin/operators` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Create an ACTIVE bus operator</summary>

Trường bắt buộc trong body gồm `name`, `address`, `phone`, `email`.

```json
{
  "name": "Xe mẫu",
  "address": "12 Nguyễn Trãi, Hà Nội",
  "phone": "0912345678",
  "email": "operator@example.com"
}
```

- HTTP 201 · OperatorResponse · Operator created
- Mã lỗi trong đặc tả gồm 400, 401, 403, 409.

</details>

### updateOperator

`PUT /api/admin/operators/{operatorId}` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Update a bus operator and its status</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `operatorId` **\*** | path | string |  |

Trường bắt buộc trong body gồm `name`, `address`, `phone`, `email`, `status`.

```json
{
  "name": "Xe mẫu",
  "address": "12 Nguyễn Trãi, Hà Nội",
  "phone": "0912345678",
  "email": "operator@example.com",
  "status": "ACTIVE"
}
```

- HTTP 200 · OperatorResponse · Operator updated
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

## Admin Routes

### adminListRoutes

`GET /api/admin/routes` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>List or filter routes</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `originId` | query | string |  |
| `destinationId` | query | string |  |
| `status` | query | ActiveStatus |  |

- HTTP 200 · RouteResponse[] · Routes
- Mã lỗi trong đặc tả gồm 400, 401, 403.

</details>

### createRoute

`POST /api/admin/routes` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Create an ACTIVE directed route</summary>

Trường bắt buộc trong body gồm `originId`, `destinationId`, `estimatedDurationMinutes`.

```json
{
  "originId": "101",
  "destinationId": "102",
  "estimatedDurationMinutes": 180
}
```

- HTTP 201 · RouteResponse · Route created
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

### updateRoute

`PUT /api/admin/routes/{routeId}` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Update a route</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `routeId` **\*** | path | string |  |

Trường bắt buộc trong body gồm `originId`, `destinationId`, `estimatedDurationMinutes`, `status`.

```json
{
  "originId": "101",
  "destinationId": "102",
  "estimatedDurationMinutes": 180,
  "status": "ACTIVE"
}
```

- HTTP 200 · RouteResponse · Route updated
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

## Admin Vehicles

### adminListVehicles

`GET /api/admin/vehicles` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>List or filter vehicles</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `q` | query | string |  |
| `operatorId` | query | string |  |
| `status` | query | VehicleStatus |  |

- HTTP 200 · VehicleResponse[] · Vehicles
- Mã lỗi trong đặc tả gồm 400, 401, 403.

</details>

### createVehicle

`POST /api/admin/vehicles` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Create an ACTIVE vehicle with optional assigned seatLabels</summary>

Trường bắt buộc trong body gồm `operatorId`, `licensePlate`, `vehicleType`, `seatCapacity`.

```json
{
  "operatorId": "201",
  "licensePlate": "29B-12345",
  "vehicleType": "Limousine",
  "seatCapacity": 4,
  "seatLabels": [
    "A1",
    "A2",
    "B1",
    "B2"
  ]
}
```

- HTTP 201 · VehicleResponse · Vehicle created
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>

### updateVehicle

`PUT /api/admin/vehicles/{vehicleId}` · ADMIN hoặc SUPER_ADMIN

<details>
<summary>Update a vehicle's operatorId and status (plate, type, capacity, seatLabels are immutable)</summary>

| Tham số | Vị trí | Kiểu | Ghi chú |
|---|---|---|---|
| `vehicleId` **\*** | path | string |  |

Trường bắt buộc trong body gồm `operatorId`, `licensePlate`, `vehicleType`, `seatCapacity`, `status`.

```json
{
  "operatorId": "201",
  "licensePlate": "29B-12345",
  "vehicleType": "Limousine",
  "seatCapacity": 4,
  "seatLabels": [
    "A1",
    "A2",
    "B1",
    "B2"
  ],
  "status": "ACTIVE"
}
```

- HTTP 200 · VehicleResponse · Vehicle updated
- Mã lỗi trong đặc tả gồm 400, 401, 403, 404, 409.

</details>
