package vn.edu.ut.its.dto.request;

import vn.edu.ut.its.constant.PaymentMethod;
import vn.edu.ut.its.constant.FeeType;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * DTO for receiving payment creation data from client requests.
 * Ràng buộc nghiệp vụ: Bắt buộc phải truyền 1 trong 2 tham số ride_session_id hoặc booking_id.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PaymentRequestDTO {
    private Long rideSessionId;
    private Long bookingId;
    @NotNull(message = "Số tiền thanh toán không được để trống.")
    @DecimalMin(value = "0.01", message = "Số tiền thanh toán phải lớn hơn 0.")
    @Digits(integer = 8, fraction = 2, message = "Số tiền có tối đa 8 chữ số nguyên và 2 chữ số thập phân.")
    private BigDecimal amount;
    @NotNull(message = "Phương thức thanh toán không được để trống.")
    private PaymentMethod paymentMethod;
    @NotNull(message = "Loại phí không được để trống.")
    private FeeType feeType;
}
