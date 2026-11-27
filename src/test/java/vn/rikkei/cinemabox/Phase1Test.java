package vn.rikkei.cinemabox;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
class Phase1Test {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String readSql(String relativePath) throws Exception {
        return Files.readString(Path.of(relativePath)).trim();
    }

    @Test
    void sqlI1_phimHanhDong() throws Exception {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(readSql("sql/intern/i1_phim_hanh_dong.sql"));
        assertEquals(4, rows.size());
        assertEquals(List.of("TITLE", "RELEASE_DATE"), rows.get(0).keySet().stream().map(String::toUpperCase).toList());
        assertEquals("Cuộc Đua Cuối Cùng", rows.get(0).get("TITLE"));
        assertEquals("Biệt Đội Sấm Sét", rows.get(1).get("TITLE"));
        assertEquals("Hành Tinh Cát Đỏ", rows.get(2).get("TITLE"));
        assertEquals("Mật Mã Biển Đông", rows.get(3).get("TITLE"));
    }

    @Test
    void sqlI2_suatChieu0512() throws Exception {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(readSql("sql/intern/i2_suat_chieu_05_12.sql"));
        assertEquals(6, rows.size());
        assertEquals(List.of("TITLE", "ROOM_NAME", "START_TIME", "AVAILABLE_SEATS"),
                rows.get(0).keySet().stream().map(String::toUpperCase).toList());
        // Hai suất cùng 14:00:00 phải xếp Phòng 2 trước Phòng IMAX
        assertEquals("Phòng 2", rows.get(2).get("ROOM_NAME"));
        assertEquals("Phòng IMAX", rows.get(3).get("ROOM_NAME"));
    }

    @Test
    void sqlI3_veCuaKhach() throws Exception {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(readSql("sql/intern/i3_ve_cua_khach.sql"));
        assertEquals(3, rows.size());
        assertEquals(List.of("BOOKING_ID", "TITLE", "START_TIME", "QUANTITY", "TOTAL_AMOUNT"),
                rows.get(0).keySet().stream().map(String::toUpperCase).toList());
        assertEquals(1L, ((Number) rows.get(0).get("BOOKING_ID")).longValue());
        assertEquals(13L, ((Number) rows.get(1).get("BOOKING_ID")).longValue());
        assertEquals(2L, ((Number) rows.get(2).get("BOOKING_ID")).longValue());
    }

    @Test
    void sqlF1_bangReviewsVaRangBuoc() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS reviews");
        try {
            jdbcTemplate.execute(readSql("sql/fresher/f1_reviews.sql"));

            // Chèn hợp lệ (content NULL, created_at mặc định)
            jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating) VALUES (1, 1, 5)");
            Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM reviews WHERE customer_id = 1 AND movie_id = 1");
            assertNotNull(row.get("ID"));
            assertNotNull(row.get("CREATED_AT"));
            assertNull(row.get("CONTENT"));

            // Trùng (customer_id, movie_id)
            assertThrows(DataAccessException.class,
                    () -> jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating) VALUES (1, 1, 4)"));

            // Rating ngoài 1..5
            assertThrows(DataAccessException.class,
                    () -> jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating) VALUES (1, 2, 0)"));
            assertThrows(DataAccessException.class,
                    () -> jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating) VALUES (1, 2, 6)"));

            // FK không tồn tại
            assertThrows(DataAccessException.class,
                    () -> jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating) VALUES (9999, 1, 5)"));
            assertThrows(DataAccessException.class,
                    () -> jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating) VALUES (1, 9999, 5)"));

            // Content quá 500 ký tự
            String over500 = "a".repeat(501);
            assertThrows(DataAccessException.class,
                    () -> jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating, content) VALUES (2, 1, 5, ?)", over500));

            // Cột bắt buộc NULL
            assertThrows(DataAccessException.class,
                    () -> jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating) VALUES (2, 1, NULL)"));
        } finally {
            jdbcTemplate.execute("DROP TABLE IF EXISTS reviews");
        }
    }

    @Test
    void sqlF2_doanhThuTheoPhim() throws Exception {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(readSql("sql/fresher/f2_doanh_thu_theo_phim.sql"));
        assertEquals(10, rows.size());
        assertEquals(List.of("TITLE", "SO_VE", "DOANH_THU"),
                rows.get(0).keySet().stream().map(String::toUpperCase).toList());
        // Phim chưa bán vé phải có so_ve = 0, doanh_thu = 0
        Map<String, Object> rongCon = rows.stream()
                .filter(r -> "Vũ Điệu Rồng Con".equals(r.get("TITLE")))
                .findFirst()
                .orElseThrow();
        assertEquals(0L, ((Number) rongCon.get("SO_VE")).longValue());
        assertEquals(0L, ((Number) rongCon.get("DOANH_THU")).longValue());
    }

    @Test
    void sqlF3_khachChiTieuCao() throws Exception {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(readSql("sql/fresher/f3_khach_chi_tieu_cao.sql"));
        assertEquals(4, rows.size());
        assertEquals(List.of("FULL_NAME", "EMAIL", "SO_LAN_DAT", "TONG_CHI_TIEU"),
                rows.get(0).keySet().stream().map(String::toUpperCase).toList());
        assertEquals("binh.tran@example.com", rows.get(0).get("EMAIL"));
        assertEquals(3L, ((Number) rows.get(0).get("SO_LAN_DAT")).longValue());
        assertEquals(800000L, ((Number) rows.get(0).get("TONG_CHI_TIEU")).longValue());
    }

    @Test
    void showtimeApi_thanhCongVa404() throws Exception {
        mvc.perform(get("/api/showtimes/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.movieTitle").value("Biệt Đội Sấm Sét"))
                .andExpect(jsonPath("$.roomName").value("Phòng IMAX"))
                .andExpect(jsonPath("$.startTime").value("2026-12-04T19:00:00"))
                .andExpect(jsonPath("$.price").value(120000))
                .andExpect(jsonPath("$.availableSeats").value(35));

        mvc.perform(get("/api/showtimes/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/showtimes/9999"));
    }

    @Test
    @Transactional
    void customerApi_taoXemPhanTrangVaLoi() throws Exception {
        // Tạo hợp lệ mặc định STANDARD
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Trần Thị Thu","email":"thu.tran@example.com","phone":"0912345678"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.fullName").value("Trần Thị Thu"))
                .andExpect(jsonPath("$.email").value("thu.tran@example.com"))
                .andExpect(jsonPath("$.phone").value("0912345678"))
                .andExpect(jsonPath("$.memberLevel").value("STANDARD"))
                .andExpect(jsonPath("$.createdAt").isString());

        // Trùng email -> 409 CONFLICT
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Trùng","email":"an.nguyen@example.com"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("CONFLICT"));

        // Validation lỗi nhiều trường -> 400 VALIDATION_FAILED
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"   ","email":"khong-hop-le","phone":"123","memberLevel":"VIP"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[*].field", containsInAnyOrder("fullName", "email", "phone", "memberLevel")));

        // JSON hỏng -> 400 BAD_REQUEST
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{broken json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        // Xem chi tiết & 404
        mvc.perform(get("/api/customers/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("an.nguyen@example.com"));

        mvc.perform(get("/api/customers/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Phân trang mặc định & vượt trang
        mvc.perform(get("/api/customers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.content", hasSize(9)))
                .andExpect(jsonPath("$.totalElements").value(9));

        mvc.perform(get("/api/customers?page=50&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(9));

        // Tham số sai -> 400 BAD_REQUEST
        mvc.perform(get("/api/customers?page=-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/customers?size=51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/customers?page=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }
}
