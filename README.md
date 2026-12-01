# ITS-Shared-Mobility

Đồ án Hệ thống giao thông thông minh mô phỏng dịch vụ chia sẻ xe đạp và xe máy điện tại TP. Hồ Chí Minh. Người dùng tìm xe, đặt giữ, quét QR và mô phỏng chuyến đi trên Android. Quản trị viên theo dõi đội xe, trạm, lượt giữ và cước chuyến trên web.

## ITS Mobility v1.0.0 – Academic Demo Release

**[Tải APK đã ký](https://github.com/tudptse17520/ITS-Shared-Mobility/releases/download/v1.0.0/ITS-Mobility-v1.0.0.apk)** · [Ghi chú phát hành và SHA-256](https://github.com/tudptse17520/ITS-Shared-Mobility/releases/tag/v1.0.0) · [Cổng demo](https://its-shared-mobility.web.app/) · [Mở Web Admin và Driver Portal](https://its-shared-mobility.vercel.app/login)

1. Trên **Android 8.0 trở lên**, mở tệp APK đã tải và cho phép cài đặt từ nguồn đó nếu Android yêu cầu.
2. Đăng nhập bằng một tài khoản USER có sẵn (`user`, `thanh.tu`, `hoang.nam` hoặc `minh.nguyet`). Nhận mật khẩu từ nhóm đồ án.
3. Mở bản đồ để tìm xe và thử luồng đặt giữ hoặc mô phỏng chuyến đi.

Lần truy cập đầu có thể chậm khi Render khởi động lại từ trạng thái ngủ. VNPay Sandbox đang tạm dừng trong bản demo.

## Video demo

- [Android – Demo luồng sử dụng ứng dụng](docs/recordings/mobile_its_demo.mp4)
- [Web – Demo ứng dụng web](docs/recordings/web_its_test.mp4)

## Kiến trúc

| Thành phần | Công nghệ và vai trò |
| --- | --- |
| [Android](mobile-android/) | Kotlin, Jetpack Compose. Bản đồ, QR, đặt giữ và mô phỏng chuyến đi. |
| [Web Admin và Driver Portal](frontend/) | Next.js 16, TypeScript. Quản lý đội xe, xem báo cáo và hồ sơ khách thuê. |
| [Backend API](backend/) | Spring Boot 3.5, Java 17, JWT và Flyway. Xử lý nghiệp vụ và gửi dữ liệu vị trí, pin, trạng thái khóa qua SSE. |
| [Cổng demo](firebase-public/) | Firebase Hosting. Liên kết đến APK, Web và tài liệu API. |

Bản demo dùng API HTTPS trên Render, PostgreSQL trên Neon và Web trên Vercel. Môi trường local có thể dùng SQL Server 2022 hoặc PostgreSQL 17/18. [Sơ đồ kiến trúc](docs/diagrams/fig_3_2_architecture.png) · [Swagger của bản demo](https://its-shared-mobility-api.onrender.com/swagger-ui/index.html)

## Chạy local

Chạy các khối lệnh dưới đây từ thư mục gốc của repo, mỗi phân hệ trong một terminal riêng. Các tệp `.env`, `.env.local` và `local.properties` chứa cấu hình riêng của máy và cần được giữ ngoài Git.

### Backend

Cần JDK 17 và một cơ sở dữ liệu local. Sau khi sao chép tệp mẫu, điền `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` và `JWT_SECRET` dài ít nhất 32 ký tự. Với PostgreSQL, đặt thêm `DB_DRIVER=org.postgresql.Driver`.

```bash
cd backend
cp .env.example .env
# Điền cấu hình trước khi khởi động
./mvnw spring-boot:run
```

Kiểm tra [readiness local](http://localhost:8080/actuator/health/readiness). Với DB demo **trống**, có thể đặt `ITS_DEMO_SEED=true` cùng `ITS_DEMO_PASSWORD` dài ít nhất 12 ký tự. Với DB đã có dữ liệu, xem [hướng dẫn nâng cấp lược đồ](backend/README.md#upgrade-an-existing-database).

### Web

Cần Node.js 20.9 trở lên. Bản CI dùng Node.js 22. Tệp mẫu trỏ tới API local ở cổng `8080`. `NEXT_PUBLIC_VIETMAP_API_KEY` là tùy chọn.

```bash
cd frontend
cp .env.example .env.local
npm ci
npm run dev
```

Mở [Web local](http://localhost:3000/). [Cấu trúc frontend và danh sách màn hình](frontend/README.md#web-routes).

### Android

Cần JDK 17 và Android SDK Platform 35. Mở `mobile-android/` trong Android Studio, sao chép [tệp cấu hình mẫu](mobile-android/local.properties.example) thành `local.properties` và điền `sdk.dir`. Bản debug trên máy ảo Android dùng `http://10.0.2.2:8080/api/v1/`. Trên thiết bị thật, đặt `API_BASE_URL` thành địa chỉ API mà thiết bị truy cập được.

```bash
cd mobile-android
./gradlew :app:assembleDebug
```

Bản debug và bản release dùng cùng Application ID và chữ ký khác nhau. Dùng thiết bị thử riêng nếu cần giữ dữ liệu cục bộ của bản debug. Trên Windows, dùng `.\mvnw.cmd` và `.\gradlew.bat` thay cho các lệnh wrapper ở trên.

## Kiểm thử và bàn giao

| Phân hệ | Lệnh chạy trong thư mục tương ứng |
| --- | --- |
| Backend | `./mvnw verify` với DB kiểm thử dùng một lần, cấu hình qua `ITS_TEST_DB_*`. |
| Web | `npm ci`, `npx tsc --noEmit`, `npm run lint`, `npm run build`. |
| Android | `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease`. |

[GitHub Actions](.github/workflows/ci.yml) kiểm tra backend và Flyway trên SQL Server 2022, PostgreSQL 17/18, rồi kiểm tra build Web và Android theo các job riêng. [Hướng dẫn bàn giao](RELEASE.md) mô tả cách ký APK, cấu hình VNPay Sandbox và kiểm tra sau triển khai.

## Tài liệu dự án

- [Báo cáo học thuật bản cuối (Word)](BaoCao_ITS_Final.docx) · [Báo cáo thực nghiệm](docs/BAO_CAO_THUC_NGHIEM_ITS.md)
- [Phạm vi nghiệp vụ](docs/PHAM_VI_NGHIEP_VU_ITS.md), gồm vòng đời đặt giữ, trả xe theo mốc 300 m và xử lý cước còn nợ.
- Sơ đồ [ca sử dụng](docs/diagrams/fig_3_1_usecase.png), [mô hình dữ liệu](docs/diagrams/fig_3_3_erd.png), [trình tự chuyến đi](docs/diagrams/fig_4_11_ride_sequence.png).
