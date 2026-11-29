# Backend Structure

```text
vn\edu\ut\its
├── config/       # Cấu hình CORS, Async, Swagger và Security (JWT)
├── constant/     # Chứa các Enum (StationDockStatus, RideSessionStatus, VehicleTypeStatus,...)
├── controller/   # Nơi tiếp nhận request từ React/Next.js
├── dto/          # Dữ liệu luân chuyển giữa FE và BE
│   ├── request/
│   └── response/
├── entity/       # Map trực tiếp với các bảng trong SQL Server
├── exception/    # Xử lý lỗi tập trung (GlobalExceptionHandler)
├── repository/   # Giao tiếp với SQL Server thông qua JPA
├── service/      # Nơi xử lý logic (Tính phí chuyến đi, ...)
│   └── impl/     # Hiện thực hóa các Interface của Service
└── util/         # Các hàm tiện ích (mã hóa mật khẩu, xử lý chuỗi, định dạng ngày tháng)
```

## Prerequisites
- Java 17
- Maven Wrapper
- SQL Server hoặc PostgreSQL

## Setup & Run
1. Navigate to the backend directory:
   ```bash
   cd backend/
   ```
2. Set up environment variables:
   Sao chép `.env.example` thành `.env`, điền thông tin DB và JWT. Với PostgreSQL, đặt `DB_DRIVER=org.postgresql.Driver`. Giữ xác thực bật.
   - Với DB demo trống, đặt `ITS_DEMO_SEED=true` và `ITS_DEMO_PASSWORD` dài ít nhất 12 ký tự. Seed bỏ qua DB đã có dữ liệu.
   - Để tạo quản trị viên riêng, giữ seed tắt và điền các biến `ITS_BOOTSTRAP_ADMIN_*` trong file mẫu.
3. Install dependencies and compile the project:
   ```bash
   .\mvnw.cmd clean compile
   ```
4. Run the application:
   ```bash
   .\mvnw.cmd spring-boot:run
   ```
The backend server will start on `http://localhost:8080`.

## Upgrade an existing database

Flyway tạo schema cho DB trống. Với DB hiện có, hãy sao lưu và thử trên bản sao. Sau khi xác nhận schema tương thích với V1, đặt `DB_BASELINE_EXISTING_SCHEMA=true` và tắt seed cho lần khởi động đầu tiên. Kiểm tra ứng dụng, đối chiếu dữ liệu rồi tắt biến baseline.

Historical payment adjustments remain in transaction history and are excluded from ride revenue. Review the upgraded records and start the backend against the copy before rolling out the upgrade.

## Integration tests

Chạy `.\mvnw.cmd test` với `ITS_TEST_DB_URL`, `ITS_TEST_DB_USERNAME`, `ITS_TEST_DB_PASSWORD` và `ITS_TEST_DB_DRIVER` trỏ vào DB dùng một lần. Các test tạo và xóa schema tại địa chỉ kiểm thử này.
