# Bài làm CinemaBox – Database + Backend

Họ tên:Nguyễn Việt Nam
Mã sinh viên:PTIT-HN-101
Lớp:Nguyễn Việt Nam

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/showtimes/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

- **Cách chọn:** Sử dụng **Pessimistic Write Lock** ở mức dòng (`@Lock(LockModeType.PESSIMISTIC_WRITE)` – tương đương `SELECT ... FOR UPDATE` trong `ShowtimeRepository.findByIdForUpdate`) kết hợp `@Transactional` trong `BookingService.create`, đồng thời thêm ràng buộc `CHECK (available_seats >= 0)` trực tiếp trong bảng `showtimes` của `schema.sql` như lớp bảo vệ cuối ở tầng cơ sở dữ liệu.
- **Vì sao chọn cách này:** Khóa theo đúng `showtime_id` giúp các request đặt vào **cùng một suất chiếu** xử lý tuần tự, không bao giờ bán vượt số ghế và không bị từ chối nhầm `409` khi thực tế vẫn còn ghế (khác với Optimistic Lock không có retry dễ bị xung đột phiên bản); trong khi các request đặt vào **hai suất chiếu khác nhau** vẫn chạy song song bình thường. Với thao tác huỷ vé (`cancel`), cũng khóa dòng `Booking` rồi khóa dòng `Showtime` để tránh cộng trùng ghế khi gọi huỷ đồng thời.
- **Cách kiểm chứng:** Đã viết các test đa luồng bằng `ExecutorService` + `CountDownLatch` trong `BookingTest` (`dongThoiMotSuat_khongBanVuotVaKhongTuChoiNham`, `dongThoiHaiSuat_caHaiDeuChinhXac`, `dongThoiLanThanhToanLoi_maTraVeVaDuLieuDung`) và test ràng buộc DB (`csdlTuChanSoGheAm`), chạy `mvn test` đều xanh.

### Cách bạn hoàn tác khi thanh toán lỗi

- Toàn bộ luồng đặt vé trong `BookingService.create` chạy bên trong `@Transactional`. Sau khi kiểm tra đủ ghế và trừ `available_seats` (gọi `saveAndFlush`), hệ thống mới gọi `paymentGateway.charge(customerId, totalAmount)`.
- Khi cổng thanh toán từ chối (tổng tiền > 1.000.000đ), `FakePaymentGateway` ném `PaymentFailedException` (kế thừa `RuntimeException`), Spring tự động **rollback toàn bộ transaction** — số ghế `available_seats` được khôi phục nguyên trạng, không có bản ghi `bookings` nào được lưu, và `GlobalExceptionHandler` chuyển ngoại lệ này thành HTTP `402 PAYMENT_FAILED` theo đúng định dạng `ApiError`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

- **`Phase1Test`** (`src/test/java/vn/rikkei/cinemabox/Phase1Test.java`):
  - `sqlI1_phimHanhDong`, `sqlI2_suatChieu0512`, `sqlI3_veCuaKhach`: kiểm tra tập dòng, tên cột và thứ tự sắp xếp của 3 truy vấn Intern.
  - `sqlF1_bangReviewsVaRangBuoc`: kiểm tra tạo bảng `reviews`, tự tăng `id`, mặc định `created_at`, và chặn vi phạm FK, `CHECK (1..5)`, `UNIQUE (customer_id, movie_id)`, `NOT NULL`, `VARCHAR(500)`.
  - `sqlF2_doanhThuTheoPhim`, `sqlF3_khachChiTieuCao`: kiểm tra số liệu `COALESCE`/chỉ tính `CONFIRMED`, tên cột và thứ tự sắp xếp.
  - `showtimeApi_thanhCongVa404`: kiểm tra `GET /api/showtimes/{id}` (200 đủ 6 trường, định dạng `startTime`, 404 `NOT_FOUND`).
  - `customerApi_taoXemPhanTrangVaLoi`: kiểm tra `POST`/`GET` khách hàng, mặc định `STANDARD`, trùng email `409 CONFLICT`, lỗi validation `400 VALIDATION_FAILED`, JSON hỏng và tham số phân trang sai `400 BAD_REQUEST`.
- **`BookingTest`** (`src/test/java/vn/rikkei/cinemabox/BookingTest.java`):
  - `datVeThanhCong_standardVaGoldGiam10PhanTram`: kiểm tra đặt vé 201 đúng body, tính giảm 10% làm tròn xuống tới đồng cho hạng `GOLD`, trừ ghế và lưu `payment_ref`.
  - `duLieuSaiVaKhongTimThay_tra400Va404`: kiểm tra validation 400, JSON hỏng 400, khách hoặc suất chiếu không tồn tại 404.
  - `datDungBangSoGheVaVuotSoGhe_tra201Va409`: kiểm tra đặt đúng bằng số ghế còn lại thành công, vượt số ghế trả `409 NOT_ENOUGH_SEATS` và không đổi DB.
  - `thanhToanBiTuChoi_tra402VaHoanTacDuLieu`: kiểm tra giao dịch > 1.000.000đ trả `402 PAYMENT_FAILED`, `available_seats` giữ nguyên và không có vé `CONFIRMED` nào được lưu.
  - `csdlTuChanSoGheAm`: kiểm tra ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql` tự chặn cập nhật số ghế âm.
  - `huyVeConfirmed_traLaiGheVaChanHuyLai`: kiểm tra `POST /api/bookings/{id}/cancel` chuyển `CANCELLED` và trả lại ghế (200), gọi huỷ lại trả `409 INVALID_STATE`, id lạ trả `404 NOT_FOUND`.
  - `dongThoiMotSuat_khongBanVuotVaKhongTuChoiNham`: 12 luồng cùng đặt vào suất 5 ghế → đúng 5 thành công (201), 7 từ chối (409), ghế còn 0, khớp số vé `CONFIRMED`.
  - `dongThoiHaiSuat_caHaiDeuChinhXac`: 16 luồng đặt đồng thời vào 2 suất chiếu khác nhau → cả hai suất đều không bán vượt và khớp số ghế.
  - `dongThoiLanThanhToanLoi_maTraVeVaDuLieuDung`: 5 luồng hợp lệ lẫn 4 luồng thanh toán lỗi (> 1.000.000đ) chạy đồng thời vào cùng 1 suất → 5 luồng trả 201, 4 luồng trả 402, ghế ban đầu = ghế còn lại + vé `CONFIRMED` mới.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Cách chống bán vượt số ghế khi nhiều request đặt vé đồng thời và không từ chối nhầm khi lẫn request thanh toán lỗi | So sánh Pessimistic Lock (`SELECT ... FOR UPDATE`) trong 1 transaction với phương án tách 2 transaction (giữ chỗ rồi hoàn lại nếu thanh toán lỗi) | **Giữ** Pessimistic Lock (`@Lock(LockModeType.PESSIMISTIC_WRITE)`) giữ khoá trong transaction và **bỏ** cách tách 2 transaction, vì tách transaction sẽ khiến request hợp lệ đến sau bị `409` oan trong lúc request thanh toán lỗi đang giữ chỗ tạm. Đã kiểm chứng bằng test `dongThoiLanThanhToanLoi_maTraVeVaDuLieuDung` trong `BookingTest` (`mvn test` xanh). |
| 2 | Cách tính giảm 10% làm tròn xuống tới đồng cho khách hạng GOLD | Dùng số nguyên `(rawAmount * 9L) / 10L` thay vì nhân `0.9` bằng `double` | **Giữ** phép tính nguyên `(rawAmount * 9L) / 10L` để tránh sai số dấu phẩy động và tự làm tròn xuống; đã kiểm chứng với giá vé lẻ `12345` → `11110` trong `datVeThanhCong_standardVaGoldGiam10PhanTram`. |
| 3 | Cách thiết kế API huỷ vé an toàn khi gọi đồng thời và kiểm thử tự động | Khoá dòng `Booking` rồi khoá dòng `Showtime` trong `@Transactional`, kiểm tra trạng thái `CONFIRMED` rồi mới đổi `CANCELLED` và cộng ghế; thêm `CHECK (available_seats >= 0)` trong `schema.sql` | **Giữ** toàn bộ và **bổ sung** dọn dữ liệu suất chiếu tạm sau mỗi test trong `BookingTest` để không ảnh hưởng dữ liệu mẫu của các test khác. Đã kiểm chứng toàn bộ bằng `mvn test` (19/19 test xanh). |
