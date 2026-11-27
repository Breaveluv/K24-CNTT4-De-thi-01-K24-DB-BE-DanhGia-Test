package vn.rikkei.cinemabox;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.movie.Movie;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.Room;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest
@AutoConfigureMockMvc
class BookingTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    private Long createTempShowtime(long price, int availableSeats) {
        Movie movie = movieRepository.findById(1L).orElseThrow();
        Room room = roomRepository.findById(1L).orElseThrow();
        Showtime s = new Showtime();
        s.setMovie(movie);
        s.setRoom(room);
        s.setStartTime(LocalDateTime.of(2026, 12, 20, 19, 0, 0));
        s.setPrice(price);
        s.setAvailableSeats(availableSeats);
        return showtimeRepository.saveAndFlush(s).getId();
    }

    private void cleanupTempShowtime(Long showtimeId) {
        if (showtimeId != null) {
            jdbcTemplate.update("DELETE FROM bookings WHERE showtime_id = ?", showtimeId);
            jdbcTemplate.update("DELETE FROM showtimes WHERE id = ?", showtimeId);
        }
    }

    private int getAvailableSeats(Long showtimeId) {
        Integer seats = jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = ?", Integer.class, showtimeId);
        return seats == null ? -1 : seats;
    }

    private int getConfirmedQuantitySum(Long showtimeId) {
        Integer sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, showtimeId);
        return sum == null ? 0 : sum;
    }

    private int getConfirmedWithoutPaymentRef(Long showtimeId) {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED' AND (payment_ref IS NULL OR payment_ref = '')",
                Integer.class, showtimeId);
        return cnt == null ? 0 : cnt;
    }

    @Test
    void datVeThanhCong_standardVaGoldGiam10PhanTram() throws Exception {
        Long showtimeId = createTempShowtime(12345L, 10);
        try {
            // Khách STANDARD (id=2): 12345 * 2 = 24690
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"customerId": 2, "showtimeId": %d, "quantity": 2}
                                    """.formatted(showtimeId)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").isNumber())
                    .andExpect(jsonPath("$.customerId").value(2))
                    .andExpect(jsonPath("$.showtimeId").value(showtimeId))
                    .andExpect(jsonPath("$.quantity").value(2))
                    .andExpect(jsonPath("$.totalAmount").value(24690))
                    .andExpect(jsonPath("$.status").value("CONFIRMED"))
                    .andExpect(jsonPath("$.paymentRef", startsWith("PAY-")))
                    .andExpect(jsonPath("$.createdAt").isString());

            // Khách GOLD (id=1): floor(12345 * 0.9) = 11110
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"customerId": 1, "showtimeId": %d, "quantity": 1}
                                    """.formatted(showtimeId)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.totalAmount").value(11110))
                    .andExpect(jsonPath("$.status").value("CONFIRMED"))
                    .andExpect(jsonPath("$.paymentRef", startsWith("PAY-")));

            assertEquals(7, getAvailableSeats(showtimeId));
            assertEquals(3, getConfirmedQuantitySum(showtimeId));
            assertEquals(0, getConfirmedWithoutPaymentRef(showtimeId));
        } finally {
            cleanupTempShowtime(showtimeId);
        }
    }

    @Test
    void duLieuSaiVaKhongTimThay_tra400Va404() throws Exception {
        // Thiếu trường & quantity ngoài 1..10
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity": 11}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[*].field", containsInAnyOrder("customerId", "showtimeId", "quantity")));

        // JSON hỏng
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        // Khách không tồn tại
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 9999, "showtimeId": 1, "quantity": 1}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Suất chiếu không tồn tại
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 1, "showtimeId": 9999, "quantity": 1}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void datDungBangSoGheVaVuotSoGhe_tra201Va409() throws Exception {
        Long showtimeId = createTempShowtime(50000L, 3);
        try {
            // Vượt số ghế -> 409 NOT_ENOUGH_SEATS, không đổi dữ liệu
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"customerId": 2, "showtimeId": %d, "quantity": 4}
                                    """.formatted(showtimeId)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

            assertEquals(3, getAvailableSeats(showtimeId));
            assertEquals(0, getConfirmedQuantitySum(showtimeId));

            // Đặt đúng bằng số ghế còn lại (3) -> 201
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"customerId": 2, "showtimeId": %d, "quantity": 3}
                                    """.formatted(showtimeId)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("CONFIRMED"));

            assertEquals(0, getAvailableSeats(showtimeId));
            assertEquals(3, getConfirmedQuantitySum(showtimeId));

            // Đặt thêm 1 ghế -> 409 NOT_ENOUGH_SEATS
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"customerId": 2, "showtimeId": %d, "quantity": 1}
                                    """.formatted(showtimeId)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

            assertEquals(0, getAvailableSeats(showtimeId));
        } finally {
            cleanupTempShowtime(showtimeId);
        }
    }

    @Test
    void thanhToanBiTuChoi_tra402VaHoanTacDuLieu() throws Exception {
        // Giá 200.000 x 6 vé = 1.200.000 > hạn mức 1.000.000 của FakePaymentGateway
        Long showtimeId = createTempShowtime(200000L, 10);
        try {
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"customerId": 2, "showtimeId": %d, "quantity": 6}
                                    """.formatted(showtimeId)))
                    .andExpect(status().isPaymentRequired())
                    .andExpect(jsonPath("$.status").value(402))
                    .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

            // Dữ liệu phải được hoàn tác hoàn toàn
            assertEquals(10, getAvailableSeats(showtimeId));
            assertEquals(0, getConfirmedQuantitySum(showtimeId));
            Integer totalRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM bookings WHERE showtime_id = ?", Integer.class, showtimeId);
            assertEquals(0, totalRows);
        } finally {
            cleanupTempShowtime(showtimeId);
        }
    }

    @Test
    void csdlTuChanSoGheAm() {
        Long showtimeId = createTempShowtime(80000L, 5);
        try {
            assertThrows(DataAccessException.class,
                    () -> jdbcTemplate.update("UPDATE showtimes SET available_seats = -1 WHERE id = ?", showtimeId));
            assertEquals(5, getAvailableSeats(showtimeId));
        } finally {
            cleanupTempShowtime(showtimeId);
        }
    }

    @Test
    void huyVeConfirmed_traLaiGheVaChanHuyLai() throws Exception {
        Long showtimeId = createTempShowtime(80000L, 5);
        try {
            MvcResult created = mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"customerId": 2, "showtimeId": %d, "quantity": 2}
                                    """.formatted(showtimeId)))
                    .andExpect(status().isCreated())
                    .andReturn();

            JsonNode json = objectMapper.readTree(created.getResponse().getContentAsString());
            long bookingId = json.get("id").asLong();
            assertEquals(3, getAvailableSeats(showtimeId));

            // Huỷ lần 1 -> 200, status CANCELLED, ghế trả lại 5
            mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(bookingId))
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.quantity").value(2));

            assertEquals(5, getAvailableSeats(showtimeId));

            // Huỷ lần 2 -> 409 INVALID_STATE, không cộng thêm ghế
            mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.error").value("INVALID_STATE"));

            assertEquals(5, getAvailableSeats(showtimeId));

            // Huỷ vé không tồn tại -> 404 NOT_FOUND
            mvc.perform(post("/api/bookings/999999/cancel"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error").value("NOT_FOUND"));
        } finally {
            cleanupTempShowtime(showtimeId);
        }
    }

    @Test
    void dongThoiMotSuat_khongBanVuotVaKhongTuChoiNham() throws Exception {
        int initialSeats = 5;
        int totalThreads = 12;
        Long showtimeId = createTempShowtime(80000L, initialSeats);
        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        try {
            CountDownLatch ready = new CountDownLatch(totalThreads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();

            for (int i = 0; i < totalThreads; i++) {
                Callable<Integer> task = () -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"customerId": 2, "showtimeId": %d, "quantity": 1}
                                            """.formatted(showtimeId)))
                            .andReturn()
                            .getResponse()
                            .getStatus();
                };
                futures.add(pool.submit(task));
            }

            ready.await();
            start.countDown();

            int createdCount = 0;
            int conflictCount = 0;
            for (Future<Integer> f : futures) {
                int code = f.get();
                if (code == 201) {
                    createdCount++;
                } else if (code == 409) {
                    conflictCount++;
                } else {
                    fail("Mã HTTP không mong đợi: " + code);
                }
            }

            assertEquals(initialSeats, createdCount);
            assertEquals(totalThreads - initialSeats, conflictCount);
            assertEquals(0, getAvailableSeats(showtimeId));
            assertEquals(initialSeats, getConfirmedQuantitySum(showtimeId));
            assertEquals(0, getConfirmedWithoutPaymentRef(showtimeId));
        } finally {
            pool.shutdownNow();
            cleanupTempShowtime(showtimeId);
        }
    }

    @Test
    void dongThoiHaiSuat_caHaiDeuChinhXac() throws Exception {
        Long showtimeA = createTempShowtime(70000L, 4);
        Long showtimeB = createTempShowtime(90000L, 6);
        int threadsPerShowtime = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threadsPerShowtime * 2);
        try {
            CountDownLatch ready = new CountDownLatch(threadsPerShowtime * 2);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futuresA = new ArrayList<>();
            List<Future<Integer>> futuresB = new ArrayList<>();

            for (int i = 0; i < threadsPerShowtime; i++) {
                futuresA.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"customerId": 2, "showtimeId": %d, "quantity": 1}
                                            """.formatted(showtimeA)))
                            .andReturn().getResponse().getStatus();
                }));
                futuresB.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"customerId": 2, "showtimeId": %d, "quantity": 1}
                                            """.formatted(showtimeB)))
                            .andReturn().getResponse().getStatus();
                }));
            }

            ready.await();
            start.countDown();

            long okA = futuresA.stream().map(f -> {
                try { return f.get(); } catch (Exception e) { throw new RuntimeException(e); }
            }).filter(c -> c == 201).count();

            long okB = futuresB.stream().map(f -> {
                try { return f.get(); } catch (Exception e) { throw new RuntimeException(e); }
            }).filter(c -> c == 201).count();

            assertEquals(4, okA);
            assertEquals(6, okB);
            assertEquals(0, getAvailableSeats(showtimeA));
            assertEquals(0, getAvailableSeats(showtimeB));
            assertEquals(4, getConfirmedQuantitySum(showtimeA));
            assertEquals(6, getConfirmedQuantitySum(showtimeB));
        } finally {
            pool.shutdownNow();
            cleanupTempShowtime(showtimeA);
            cleanupTempShowtime(showtimeB);
        }
    }

    @Test
    void dongThoiLanThanhToanLoi_maTraVeVaDuLieuDung() throws Exception {
        // 12 ghế, giá 150.000đ:
        // - 5 luồng hợp lệ đặt 1 vé (150k <= 1M) -> tất cả 5 phải 201
        // - 4 luồng lỗi thanh toán đặt 7 vé (1.050k > 1M) -> luôn đủ ghế (>=7) nên tất cả 4 chạm PaymentGateway và phải 402
        int initialSeats = 12;
        int validRequests = 5;
        int failPaymentRequests = 4;
        Long showtimeId = createTempShowtime(150000L, initialSeats);
        ExecutorService pool = Executors.newFixedThreadPool(validRequests + failPaymentRequests);
        try {
            CountDownLatch ready = new CountDownLatch(validRequests + failPaymentRequests);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> validFutures = new ArrayList<>();
            List<Future<Integer>> failFutures = new ArrayList<>();

            for (int i = 0; i < validRequests; i++) {
                validFutures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"customerId": 2, "showtimeId": %d, "quantity": 1}
                                            """.formatted(showtimeId)))
                            .andReturn().getResponse().getStatus();
                }));
            }

            for (int i = 0; i < failPaymentRequests; i++) {
                failFutures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"customerId": 2, "showtimeId": %d, "quantity": 7}
                                            """.formatted(showtimeId)))
                            .andReturn().getResponse().getStatus();
                }));
            }

            ready.await();
            start.countDown();

            for (Future<Integer> f : validFutures) {
                assertEquals(201, f.get());
            }
            for (Future<Integer> f : failFutures) {
                assertEquals(402, f.get());
            }

            int remaining = getAvailableSeats(showtimeId);
            int sold = getConfirmedQuantitySum(showtimeId);
            assertEquals(initialSeats - validRequests, remaining);
            assertEquals(validRequests, sold);
            assertEquals(initialSeats, remaining + sold);
            assertEquals(0, getConfirmedWithoutPaymentRef(showtimeId));
        } finally {
            pool.shutdownNow();
            cleanupTempShowtime(showtimeId);
        }
    }
}
