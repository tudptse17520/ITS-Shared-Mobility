# ITS-Shared-Mobility

Hệ thống quản lý chia sẻ phương tiện giao thông thông minh (**Intelligent Transportation System – Shared Mobility**), gồm 3 phân hệ:
1. **Backend API (`backend/`)** dùng Spring Boot 3.5, Java 17, SQL Server hoặc PostgreSQL, Flyway, JWT, VNPay Sandbox và SSE.
2. **Web Admin & Driver Portal (`frontend/`)**: Next.js 16 (App Router + `proxy.ts`), TypeScript, TanStack Query, Leaflet + VietMap, SSE telemetry realtime.
3. **Mobile Android App (`mobile-android/`)**: Kotlin + Jetpack Compose, bản đồ VietMap/OpenStreetMap, quét mã QR, mô phỏng IoT GPS, giữ phiên JWT và thanh toán VNPay Sandbox.

---

## ITS Mobility v1.0.0 – Academic Demo Release

- [Tải APK đã ký](https://github.com/tudptse17520/ITS-Shared-Mobility/releases/download/v1.0.0/ITS-Mobility-v1.0.0.apk) · [Ghi chú phát hành và SHA-256](https://github.com/tudptse17520/ITS-Shared-Mobility/releases/tag/v1.0.0) · [Cổng demo](https://its-shared-mobility.web.app/).
- Mở APK trên Android 8.0 trở lên và cho phép nguồn tải cài ứng dụng nếu được hỏi. Dùng tài khoản USER có sẵn `user`, `thanh.tu`, `hoang.nam` hoặc `minh.nguyet`. Nhận mật khẩu qua nhóm đồ án. APK dùng API HTTPS trên Render và có thể mất thêm thời gian phản hồi khi Render khởi động từ trạng thái ngủ.
- Bản debug và bản release dùng cùng Application ID và khác chữ ký. Dùng thiết bị thử riêng nếu cần giữ dữ liệu cục bộ của bản debug.
- Đây là bản mô phỏng học thuật. VNPay Sandbox tạm dừng do bộ thông tin xác thực đã hết hạn. Phạm vi demo gồm bản đồ, xe, đặt giữ và mô phỏng chuyến đi.

## Cấu trúc thư mục

```text
ITS-Shared-Mobility/
├── backend/                  # Spring Boot REST API + JPA/Hibernate entities
├── frontend/                 # Next.js 16 Admin & Driver web portal
├── mobile-android/           # Kotlin Jetpack Compose Android client
├── docs/                     # Báo cáo thực nghiệm & minh chứng E2E
└── .github/workflows/ci.yml  # GitHub Actions CI cho Web, Backend & Android
```

---

## Hướng dẫn cài đặt & cấu hình biến môi trường

> **Lưu ý bảo mật:** Không commit file `.env`, `.env.local`, hay `local.properties` lên Git. Sử dụng các file `.example` đi kèm làm mẫu.

### 1. Backend (`backend/`)
- Yêu cầu JDK 17 và SQL Server 2022 hoặc PostgreSQL 17/18. Với cơ sở dữ liệu hiện có, xem [hướng dẫn nâng cấp lược đồ](backend/README.md#upgrade-an-existing-database).
- Sao chép cấu hình mẫu:
  ```bash
  cp backend/.env.example backend/.env
  ```
- Các biến môi trường quan trọng:
  - `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` cấu hình kết nối. Với PostgreSQL, đặt `DB_DRIVER=org.postgresql.Driver`. Flyway tạo lược đồ trên DB trống và Hibernate kiểm tra lược đồ khi khởi động.
  - `JWT_SECRET`: Khóa bí mật JWT (tối thiểu 32 ký tự).
  - `VNPAY_ENABLED=false` tắt VNPay Sandbox. Khi đã có thông tin hợp lệ, đặt `VNPAY_TMN_CODE` và `VNPAY_HASH_SECRET`, cấu hình `VNPAY_PAY_URL` và `VNPAY_RETURN_URL` theo mẫu, đăng ký IPN tại `/api/v1/payments/vnpay-ipn` trên API HTTPS tương ứng, rồi bật `VNPAY_ENABLED=true` và khởi động lại backend. [Đặc tả VNPay Sandbox](https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html).
  - `APP_SECURITY_REQUIRE_AUTH` (mặc định `true`): Giữ xác thực JWT cho API và các luồng SSE được bảo vệ.
  - Đặt `ITS_DEMO_SEED=true` và `ITS_DEMO_PASSWORD` dài ít nhất 12 ký tự để khởi tạo DB demo trống. Seed tự bỏ qua DB đã có dữ liệu.
- Chạy Backend & bộ kiểm thử:
  ```bash
  cd backend
  ./mvnw spring-boot:run
  ./mvnw test
  ```
  Khi chạy test, cấu hình các biến `ITS_TEST_DB_*` trỏ tới DB dùng một lần. Trên Windows PowerShell, dùng `.\mvnw.cmd`.

### 2. Web Admin & Driver Portal (`frontend/`)
- Yêu cầu: **Node.js 20.9 trở lên**. CI dùng Node.js 22.
- Sao chép biến môi trường mẫu:
  ```bash
  cp frontend/.env.example frontend/.env.local
  ```
  - `NEXT_PUBLIC_API_URL=http://localhost:8080/api/v1`
  - `NEXT_PUBLIC_VIETMAP_API_KEY`: API key VietMap (nếu để trống, bản đồ Leaflet tự fallback về OpenStreetMap).
- Cài đặt và kiểm tra:
  ```bash
  cd frontend
  npm ci
  npx tsc --noEmit
  npm run lint
  npm run build
  npm run dev
  ```

### 3. Mobile Android (`mobile-android/`)
- Yêu cầu Android SDK Platform 35 và JDK 17.
- Sao chép cấu hình mẫu `mobile-android/local.properties.example` sang `mobile-android/local.properties` và điền `sdk.dir`, `API_BASE_URL` (mặc định emulator: `http://10.0.2.2:8080/api/v1/`), `VIETMAP_API_KEY`, `MAPS_API_KEY`.
- Chạy unit test & build Debug APK:
  ```bash
  cd mobile-android
  ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --no-daemon
  ```

---

## Kiểm thử tự động & CI

Workflow [GitHub Actions](.github/workflows/ci.yml) kiểm tra các thành phần sau trên push và PR:
- `web`: `npm ci`, `npx tsc --noEmit`, `npm run lint`, `npm run build`
- Backend chạy `./mvnw verify` và khởi động JAR để kiểm tra Flyway trên SQL Server 2022 và PostgreSQL 17/18, dùng DB riêng cho từng job.
- Android chạy unit test và xuất APK debug cùng APK release chưa ký.

Các ca HTTP chạy trên máy chủ Spring Boot thật và kiểm tra nhiều tài khoản tranh cùng một xe, đặt giữ đồng thời với mở xe, giới hạn lệnh quản trị và gửi lặp thanh toán tiền mặt. Khi chạy thử với PostgreSQL 18 trên Windows, dùng `-Duser.timezone=Asia/Ho_Chi_Minh` nếu JVM của bộ kiểm thử gửi múi giờ `Asia/Saigon`.

Xem [hướng dẫn bàn giao kỹ thuật](RELEASE.md) để chuẩn bị bản ký, thử migration trên bản sao và triển khai đồng bộ.

## Quy tắc thuê và trả xe

- Mở xe dùng QR hoặc mã phương tiện. Một tài khoản chỉ giữ một xe hoặc chạy một chuyến tại một thời điểm. Lượt giữ hết hạn được giải phóng theo ngưỡng pin hiện hành.
- Trả xe lấy tọa độ gần nhất do backend ghi nhận. Hệ thống liên kết trạm hoạt động gần nhất trong 300 m. Điểm trả ngoài phạm vi đó vẫn hợp lệ trong demo và mang trạng thái ngoài trạm. Lượt thuê chính không cấp dock.
- Ba đơn giá của chuyến được lưu khi mở xe và dùng để tính cước khi trả. Chuyến chờ thanh toán xuất hiện trong lịch sử dù xe đã sẵn sàng cho lượt thuê khác. Quản trị viên ghi nhận khoản thu qua API thanh toán.
- Android khôi phục trạng thái từ API khi kết quả thao tác chưa rõ do mất kết nối. Web dùng SSE có Bearer JWT và thăm dò trong khi kết nối lại.

## Tài liệu dự án

- [Phạm vi nghiệp vụ](docs/PHAM_VI_NGHIEP_VU_ITS.md) và [báo cáo thực nghiệm](docs/BAO_CAO_THUC_NGHIEM_ITS.md).
- Sơ đồ [ca sử dụng](docs/diagrams/fig_3_1_usecase.png), [kiến trúc](docs/diagrams/fig_3_2_architecture.png), [thực thể và liên kết](docs/diagrams/fig_3_3_erd.png) và [trình tự chuyến đi](docs/diagrams/fig_4_11_ride_sequence.png). Mỗi sơ đồ có tệp `.drawio` cùng tên để chỉnh sửa.
- [Video Android của phiên bản trước](docs/recordings/mobile_its_test.mp4).
