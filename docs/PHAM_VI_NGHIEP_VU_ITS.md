# Phạm vi nghiệp vụ ITS-Shared-Mobility

Hệ thống mô phỏng dịch vụ cho thuê phương tiện chia sẻ có điểm tham chiếu tại các trạm xe công cộng. Khách thuê dùng ứng dụng Android để tìm xe, đặt giữ, quét QR mở khóa, trả xe và thanh toán. Quản trị viên dùng web để quản lý đội xe, trạm, tài khoản, bảng giá, phản ánh và xem báo cáo.

## Vòng đời điển hình

1. Xe đóng khóa và đủ pin ở trạng thái `AVAILABLE`. Đặt giữ tạo booking `CONFIRMED` và chuyển xe sang `RESERVED`. Lượt giữ hết hạn được giải phóng. Xe `RESERVED` thiếu booking hợp lệ bị chặn mở khóa cho đến khi được giải phóng.
2. Bắt đầu chuyến ghi bộ đơn giá hiện hành, chuyển xe sang `IN_USE` và tiêu thụ lượt giữ của chủ sở hữu nếu có. Lệnh quản trị không được can thiệp vào xe đang chạy. Xe `RESERVED` chỉ nhận lệnh bảo toàn lượt giữ như khóa hoặc cập nhật pin.
3. Trả xe theo tọa độ mà backend ghi nhận. Trạm được chỉ định phải hoạt động và nằm trong 300 m. Khi để hệ thống tự chọn, xe được gán cho trạm hoạt động gần nhất trong 300 m hoặc được ghi nhận ở ngoài trạm. Quản lý dock và báo cáo sức chứa là nghiệp vụ riêng.
4. API trả `AWAITING_PAYMENT` khi chuyến đã kết thúc và còn nợ. Tiền mặt có thể gửi `Idempotency-Key` để nhận lại cùng giao dịch. VNPay Sandbox yêu cầu IPN hợp lệ hoặc đối chiếu có thẩm quyền. Các cước cũ đã chốt được giữ khi nâng cấp cơ sở dữ liệu.

## Mô hình dữ liệu

| Thành phần | Vai trò |
| --- | --- |
| `Station`, `StationZone`, `StationDock` | Trạm xe, khu trong trạm và vị trí để xe. |
| `Vehicle`, `VehicleType` | Xe và loại xe trong đội xe chia sẻ. |
| `Booking` | Lượt đặt giữ xe, có thể được sử dụng khi bắt đầu chuyến đi. |
| `RideSession` | Chuyến đi với mã chuyến, giờ bắt đầu và kết thúc, quãng đường, đơn giá đã lưu và tổng cước. |
| `Payment`, `PricingPolicy` | Giao dịch, tiền cọc, khóa yêu cầu tiền mặt và chính sách tính cước. |
| `VehicleTelemetryLog` | Lịch sử GPS, mức pin và trạng thái khóa từ mô phỏng IoT. |

## Ba phân hệ

- **Backend Spring Boot** cung cấp API xác thực, đội xe, trạm, đặt giữ, chuyến đi và thanh toán VNPay Sandbox. Mô phỏng IoT gửi dữ liệu đội xe qua SSE.
- **Web quản trị** có bản đồ đội xe tại `/admin/fleet-map`, quản lý trạm tại `/manager/stations`, theo dõi lượt giữ tại `/manager/bookings` và báo cáo tại `/manager/reports`.
- **Android** hỗ trợ tìm xe theo vị trí, mở khóa QR, theo dõi chuyến đi, lịch sử và thanh toán trong Sandbox.

Báo cáo đếm chuyến bắt đầu và kết thúc theo từng thời điểm. Tỷ lệ sử dụng dock là số liệu hiện tại tại các khu trong trạm. [Xem tài liệu kiểm thử](BAO_CAO_THUC_NGHIEM_ITS.md).
