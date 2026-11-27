package vn.rikkei.cinemabox.common;

/** Ném ra khi trùng dữ liệu duy nhất (ví dụ email đã tồn tại). */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
