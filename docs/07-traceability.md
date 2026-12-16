# Đối chiếu yêu cầu với API và kiểm thử

Mã FR lấy từ [mục 1.4](01-overview-and-requirements.md). Tên thao tác trùng với tên request trong [Postman](../requests/phase2.postman_collection.json).

Mỗi dòng dẫn đến một tình huống tiêu biểu. Một test cập nhật dữ liệu không chứng minh cả chức năng tạo và liệt kê đều đúng. Các test có đuôi IT cần hạ tầng riêng. Xem [báo cáo triển khai](deployment/README.md) để biết những bước đã chạy qua nginx.

Sửa [bảng nguồn](../tools/api/traceability.tsv) rồi chạy `node tools/api/traceability.mjs`. Dùng tùy chọn `--check` để phát hiện liên kết bị lệch sau khi đổi tên phương thức.

## FR-01 · Đăng ký tài khoản

- register · POST /api/auth/register

Xử lý tại [AuthService.register](../src/main/java/dev/busbooking/impl/services/AuthService.java).

Email mới, tài khoản chưa xác minh và một thư OTP. [AuthServiceTest.registerNormalizesContactCreatesUnverifiedUserAndSendsOtp](../src/test/java/dev/busbooking/impl/services/AuthServiceTest.java)

- register · POST /api/auth/register

Xử lý tại [AuthService.register](../src/main/java/dev/busbooking/impl/services/AuthService.java).

Đăng ký trùng không gửi thêm thư. [AuthServiceTest.registerRejectsDuplicateEmailWithoutSendingMail](../src/test/java/dev/busbooking/impl/services/AuthServiceTest.java)

## FR-02 · Xác minh email bằng OTP

- verifyEmail · POST /api/auth/verify-email

Xử lý tại [AuthService.verifyEmail](../src/main/java/dev/busbooking/impl/services/AuthService.java).

Mã đúng được dùng một lần. [AuthServiceTest.verifyEmailMarksUserVerifiedAndDeletesPendingOtp](../src/test/java/dev/busbooking/impl/services/AuthServiceTest.java)

- verifyEmail · POST /api/auth/verify-email

Xử lý tại [AuthService.verifyEmail](../src/main/java/dev/busbooking/impl/services/AuthService.java).

Vượt giới hạn thử sai thì xóa mã. [AuthServiceTest.verifyEmailDeletesPendingAndRateLimitsAfterExceedingMaxAttempts](../src/test/java/dev/busbooking/impl/services/AuthServiceTest.java)

## FR-03 · Gửi lại OTP

- resendVerification · POST /api/auth/resend-verification

Xử lý tại [AuthService.resendVerification](../src/main/java/dev/busbooking/impl/services/AuthService.java).

Không gửi thêm thư trong thời gian chờ. [AuthServiceTest.resendVerificationRejectsDuringCooldownWithoutSendingMail](../src/test/java/dev/busbooking/impl/services/AuthServiceTest.java)

## FR-04 · Đăng nhập và cấp JWT

- login · POST /api/auth/login

Xử lý tại [AuthService.login](../src/main/java/dev/busbooking/impl/services/AuthService.java).

Đăng nhập bằng tài khoản đã xác minh. [AuthServiceTest.loginReturnsTokenAndUserForVerifiedActiveAccount](../src/test/java/dev/busbooking/impl/services/AuthServiceTest.java)

- login · POST /api/auth/login

Xử lý tại [AuthService.login](../src/main/java/dev/busbooking/impl/services/AuthService.java).

Cùng thông báo lỗi cho nhiều nguyên nhân. [AuthServiceTest.loginRejectsWrongPasswordUnverifiedInactiveAndBlankWithSameError](../src/test/java/dev/busbooking/impl/services/AuthServiceTest.java)

## FR-05 · Xem và cập nhật hồ sơ

- authMe · GET /api/auth/me
- getMyProfile · GET /api/users/me

Xử lý tại [UserService.getProfile](../src/main/java/dev/busbooking/impl/services/UserService.java).

Đọc hồ sơ theo danh tính đăng nhập. [UserServiceTest.getProfileReturnsExistingUserAndRejectsMissingUser](../src/test/java/dev/busbooking/impl/services/UserServiceTest.java)

- updateMyProfile · PUT /api/users/me

Xử lý tại [UserService.updateProfile](../src/main/java/dev/busbooking/impl/services/UserService.java).

Đổi tên và điện thoại, giữ nguyên danh tính. [UserServiceTest.updateProfileUpdatesNormalizedNameAndPhonePreservingIdentityAndStatus](../src/test/java/dev/busbooking/impl/services/UserServiceTest.java)

## FR-06 · Kiểm soát truy cập

- adminListTrips · GET /api/admin/trips

Xử lý tại [Access.permits](../src/main/java/dev/busbooking/api/Access.java).

Đối chiếu quyền theo vai trò trên các nhóm API. [BusBookingApiHttpTest.rbacEnforcesRoleMatrixAcrossUserAdminAndSuperAdminRoutes](../src/test/java/dev/busbooking/api/BusBookingApiHttpTest.java)

## FR-07 · Quản lý vai trò

- changeUserRole · PUT /api/admin/users/{userId}/role

Xử lý tại [UserService.changeRole](../src/main/java/dev/busbooking/impl/services/UserService.java).

Bảo vệ cả tài khoản quản trị cao nhất đang thao tác. [UserServiceTest.changeRoleForbidsModifyingAnySuperAdminIncludingSelf](../src/test/java/dev/busbooking/impl/services/UserServiceTest.java)

## FR-08 · Tra cứu địa điểm công khai

- listPublicLocations · GET /api/locations

Xử lý tại [LocationService.search](../src/main/java/dev/busbooking/impl/services/LocationService.java).

Chuỗi tìm kiếm chỉ có khoảng trắng được bỏ qua. [LocationServiceTest.searchTrimsBlankToNullAndDelegatesQuery](../src/test/java/dev/busbooking/impl/services/LocationServiceTest.java)

## FR-09 · Tìm kiếm chuyến xe

- searchPublicTrips · GET /api/trips

Xử lý tại [TripService.searchPublic](../src/main/java/dev/busbooking/impl/services/TripService.java).

Kiểm tra tùy chọn lưu danh sách ID khi tìm kiếm. [TripCacheRedisIT.cachedTripPublicViewRepositoryCachesSearchIdsOnlyWhenEnabled](../src/test/java/dev/busbooking/integration/TripCacheRedisIT.java)

## FR-10 · Xem chi tiết chuyến

- getPublicTrip · GET /api/trips/{tripId}

Xử lý tại [TripService.getPublic](../src/main/java/dev/busbooking/impl/services/TripService.java).

Lần đọc sau lấy dữ liệu đã lưu. [TripCacheRedisIT.cachedTripPublicViewRepositoryRehydratesOnMissAndServesSubsequentHit](../src/test/java/dev/busbooking/integration/TripCacheRedisIT.java)

## FR-11 · Tạo booking giữ chỗ

- holdBooking · POST /api/v2/bookings

Xử lý tại [BookingService.hold](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Nếu thiếu thông tin hành khách thì dùng hồ sơ người mua. [BookingServiceTest.holdOpenSeatingFallsBackToUserContactCallsPspAndCreatesLedger](../src/test/java/dev/busbooking/impl/services/BookingServiceTest.java)

- holdBooking · POST /api/v2/bookings

Xử lý tại [BookingService.hold](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Cổng thanh toán từ chối thì bỏ lượt giữ. [BookingServiceTest.holdAbandonsBookingAndSkipsLedgerWhenPspRejectsOrThrows](../src/test/java/dev/busbooking/impl/services/BookingServiceTest.java)

## FR-12 · Đặt vé trực tiếp

- createBooking · POST /api/bookings

Xử lý tại [BookingService.bookLegacy](../src/main/java/dev/busbooking/impl/services/BookingService.java).

API cũ trả 410 khi bị tắt. [BusBookingApiHttpTest.bookingControllerReturns410GoneWithoutAuthWhenApiV1Disabled](../src/test/java/dev/busbooking/api/BusBookingApiHttpTest.java)

- createBooking · POST /api/bookings

Xử lý tại [BookingService.bookLegacy](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Đặt trực tiếp không tạo giao dịch qua PSP. [BookingServiceTest.holdWithoutPaymentAndBookLegacySkipPspAndLedger](../src/test/java/dev/busbooking/impl/services/BookingServiceTest.java)

## FR-13 · Kiểm soát ghế đồng thời và giới hạn giữ chỗ

- holdBooking · POST /api/v2/bookings

Xử lý tại [BookingService.hold](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Giới hạn số lượt giữ đồng thời của một người. [BookingConcurrencyIT.concurrentHoldsBySameUserEnforcePartialUniqueIndex](../src/test/java/dev/busbooking/integration/BookingConcurrencyIT.java)

- holdBooking · POST /api/v2/bookings

Xử lý tại [BookingService.hold](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Hai yêu cầu cùng ghế không thể cùng thành công. [BookingConcurrencyIT.concurrentAssignedSeatingBookingCannotDoubleBookSameSeat](../src/test/java/dev/busbooking/integration/BookingConcurrencyIT.java)

## FR-14 · Xem booking

- getBooking · GET /api/bookings/{bookingId}

Xử lý tại [BookingService.get](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Kiểm tra chủ vé, quản trị viên và vé không tồn tại. [BookingServiceTest.getEnforcesOwnerOrAdminAccessAndNotFound](../src/test/java/dev/busbooking/impl/services/BookingServiceTest.java)

- myBookingHistory · GET /api/users/me/bookings
- adminListBookings · GET /api/admin/bookings

Xử lý tại [BookingService.history](../src/main/java/dev/busbooking/impl/services/BookingService.java), [BookingService.adminSearch](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Cần đối chiếu phân trang và bộ lọc trên dữ liệu của hai người mua. Chưa gắn test cho tình huống này.

## FR-15 · Hủy booking

- cancelBooking · DELETE /api/bookings/{bookingId}

Xử lý tại [BookingService.cancel](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Phân biệt bỏ giữ chỗ với hủy vé đã trả tiền. [BookingServiceTest.cancelAbandonsHoldWithoutRefundAndCancelsConfirmedWithRefund](../src/test/java/dev/busbooking/impl/services/BookingServiceTest.java)

## FR-16 · Quản lý địa điểm

- adminListLocations · GET /api/admin/locations
- createLocation · POST /api/admin/locations
- updateLocation · PUT /api/admin/locations/{locationId}

Xử lý tại [LocationService.create](../src/main/java/dev/busbooking/impl/services/LocationService.java), [LocationService.update](../src/main/java/dev/busbooking/impl/services/LocationService.java), [LocationService.search](../src/main/java/dev/busbooking/impl/services/LocationService.java).

Chặn địa điểm trùng, cho phép sửa chính bản ghi đó. [LocationServiceTest.createAndUpdateRejectDuplicateIdentityWhileAllowingSelfUpdate](../src/test/java/dev/busbooking/impl/services/LocationServiceTest.java)

## FR-17 · Quản lý nhà xe

- adminListOperators · GET /api/admin/operators
- createOperator · POST /api/admin/operators
- updateOperator · PUT /api/admin/operators/{operatorId}

Xử lý tại [OperatorService.create](../src/main/java/dev/busbooking/impl/services/OperatorService.java), [OperatorService.update](../src/main/java/dev/busbooking/impl/services/OperatorService.java), [OperatorService.search](../src/main/java/dev/busbooking/impl/services/OperatorService.java).

Nhà xe còn xe hoạt động thì chưa thể ngừng hoạt động. [OperatorServiceTest.updateRejectsRetiringWhenOperatorOwnsInServiceVehiclesWithoutSideEffects](../src/test/java/dev/busbooking/impl/services/OperatorServiceTest.java)

## FR-18 · Quản lý phương tiện

- adminListVehicles · GET /api/admin/vehicles
- createVehicle · POST /api/admin/vehicles
- updateVehicle · PUT /api/admin/vehicles/{vehicleId}

Xử lý tại [VehicleService.create](../src/main/java/dev/busbooking/impl/services/VehicleService.java), [VehicleService.update](../src/main/java/dev/busbooking/impl/services/VehicleService.java), [VehicleService.search](../src/main/java/dev/busbooking/impl/services/VehicleService.java).

Không đổi biển số và thông tin cố định. [VehicleServiceTest.updateRejectsChangingImmutableIdentityFieldsWithoutSideEffects](../src/test/java/dev/busbooking/impl/services/VehicleServiceTest.java)

## FR-19 · Quản lý tuyến đường

- adminListRoutes · GET /api/admin/routes
- createRoute · POST /api/admin/routes
- updateRoute · PUT /api/admin/routes/{routeId}

Xử lý tại [RouteService.create](../src/main/java/dev/busbooking/impl/services/RouteService.java), [RouteService.update](../src/main/java/dev/busbooking/impl/services/RouteService.java), [RouteService.search](../src/main/java/dev/busbooking/impl/services/RouteService.java).

Tuyến từng có chuyến phải giữ nguyên hai đầu. [RouteServiceTest.updateRejectsEndpointChangeWhenRouteHasAnyTripsWithoutSideEffects](../src/test/java/dev/busbooking/impl/services/RouteServiceTest.java)

## FR-20 · Quản lý chuyến xe

- adminListTrips · GET /api/admin/trips
- createTrip · POST /api/admin/trips
- updateTrip · PUT /api/admin/trips/{tripId}

Xử lý tại [TripService.adminSearch](../src/main/java/dev/busbooking/impl/services/TripService.java), [TripService.create](../src/main/java/dev/busbooking/impl/services/TripService.java), [TripService.update](../src/main/java/dev/busbooking/impl/services/TripService.java).

Kiểm tra trạng thái, giờ xuất phát và xung đột cập nhật. [TripServiceTest.updateRejectsInvalidStateDepartedFrozenFieldsShrunkSeatsAndRaceConflict](../src/test/java/dev/busbooking/impl/services/TripServiceTest.java)

- cancelTrip · DELETE /api/admin/trips/{tripId}

Xử lý tại [TripService.cancel](../src/main/java/dev/busbooking/impl/services/TripService.java).

Hủy chuyến chỉ tạo yêu cầu hoàn tiền cho vé đã xác nhận. [BookingConcurrencyIT.tripCancelAtomicallyCancelsBookingsAndQueuesRefundOnlyForConfirmed](../src/test/java/dev/busbooking/integration/BookingConcurrencyIT.java)

## FR-21 · Xử lý kết quả thanh toán

- paymentCallback · POST /api/payments/callback

Xử lý tại [BookingService.settlePayment](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Xác minh chữ ký trước khi đọc JSON. [BusBookingApiHttpTest.paymentCallbackVerifiesSignatureBeforeParsingValidatesBodyAndSettlesPayment](../src/test/java/dev/busbooking/api/BusBookingApiHttpTest.java)

- paymentCallback · POST /api/payments/callback

Xử lý tại [BookingService.settlePayment](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Hai callback cùng giao dịch chỉ chốt một lần. [BookingConcurrencyIT.concurrentDuplicatePaymentWebhooksConfirmExactlyOnce](../src/test/java/dev/busbooking/integration/BookingConcurrencyIT.java)

- paymentCallback · POST /api/payments/callback

Xử lý tại [BookingService.settlePayment](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Tiền đến sau hạn thì trả ghế và yêu cầu hoàn tiền. [BookingServiceTest.settlePaymentReleasesExpiredHoldAndCreatesRefundOnLateApproval](../src/test/java/dev/busbooking/impl/services/BookingServiceTest.java)

## FR-22 · Thu hồi ghế quá hạn

Tác vụ định kỳ.

Xử lý tại [BookingService.sweepExpiredHolds](../src/main/java/dev/busbooking/impl/services/BookingService.java).

Tác vụ nền bỏ lượt giữ đã quá hạn. [BookingServiceTest.sweepExpiredHoldsReleasesOnlyExpiredHoldsAndCountsSuccessfulReleases](../src/test/java/dev/busbooking/impl/services/BookingServiceTest.java)

## FR-23 · Cập nhật trạng thái chuyến

Tác vụ định kỳ.

Xử lý tại [TripService.advanceTripStatuses](../src/main/java/dev/busbooking/impl/services/TripService.java).

Tác vụ nền chuyển trạng thái theo giờ đi và giờ đến. [TripServiceTest.advanceTripStatusesMovesDepartedAndBufferedArrivedTrips](../src/test/java/dev/busbooking/impl/services/TripServiceTest.java)
