package com.kiemjob.backend.service.cvparser;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Ngoại lệ chuyên biệt cho luồng phân tích và xử lý CV Rule-based.
 * Định nghĩa mã lỗi chuẩn để trả về cho Frontend hiển thị thông báo tiếng Việt chính xác.
 */
@Getter
public class CvParsingException extends RuntimeException {

    public enum ErrorCode {
        NO_PDF("NO_PDF", "CV chưa có file PDF đính kèm. Vui lòng tải lên file PDF trước khi bật tìm việc.", HttpStatus.BAD_REQUEST),
        NO_TEXT("NO_TEXT", "File PDF không chứa văn bản có thể trích xuất (có thể là ảnh scan hoặc file trắng). Vui lòng sử dụng file PDF có văn bản hoặc xuất từ Word/Canva.", HttpStatus.UNPROCESSABLE_ENTITY),
        ENCRYPTED("ENCRYPTED", "File PDF bị khóa mật khẩu hoặc có cơ chế bảo vệ quyền trích xuất. Vui lòng gỡ mật khẩu trước khi tải lên.", HttpStatus.UNPROCESSABLE_ENTITY),
        PERMISSION_DENIED("PERMISSION_DENIED", "Bạn không có quyền thao tác trên CV này.", HttpStatus.FORBIDDEN),
        TOO_LARGE("TOO_LARGE", "File PDF vượt quá dung lượng cho phép hoặc quá nhiều trang.", HttpStatus.BAD_REQUEST),
        PARSE_ERROR("PARSE_ERROR", "Không thể trích xuất hoặc phân tích nội dung file PDF. Vui lòng kiểm tra lại định dạng file.", HttpStatus.UNPROCESSABLE_ENTITY);

        private final String code;
        private final String defaultMessage;
        private final HttpStatus httpStatus;

        ErrorCode(String code, String defaultMessage, HttpStatus httpStatus) {
            this.code = code;
            this.defaultMessage = defaultMessage;
            this.httpStatus = httpStatus;
        }

        public String getCode() {
            return code;
        }

        public String getDefaultMessage() {
            return defaultMessage;
        }

        public HttpStatus getHttpStatus() {
            return httpStatus;
        }
    }

    private final ErrorCode errorCode;

    public CvParsingException(ErrorCode errorCode) {
        super(errorCode.getDefaultMessage());
        this.errorCode = errorCode;
    }

    public CvParsingException(ErrorCode errorCode, String customMessage) {
        super(customMessage != null && !customMessage.isBlank() ? customMessage : errorCode.getDefaultMessage());
        this.errorCode = errorCode;
    }

    public CvParsingException(ErrorCode errorCode, String customMessage, Throwable cause) {
        super(customMessage != null && !customMessage.isBlank() ? customMessage : errorCode.getDefaultMessage(), cause);
        this.errorCode = errorCode;
    }
}
