# Bàn giao kỹ thuật ITS-Shared-Mobility

## Xác minh từ checkout sạch

Clone đúng nhánh hoặc SHA cần duyệt. Dùng JDK 17, Node.js 22 và Android SDK Platform 35. Sao chép các file mẫu theo [README](README.md). Điền thông tin kết nối qua biến môi trường hoặc file cục bộ đã được Git bỏ qua.

1. Tạo một DB demo trống. Đặt `DB_URL`, `DB_DRIVER`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `JWT_EXPIRATION`, `ITS_DEMO_SEED=true` và `ITS_DEMO_PASSWORD`. Chạy `./mvnw spring-boot:run` trong `backend/`. Đường dẫn `/actuator/health/readiness` phải trả `UP`.
2. Tạo DB kiểm thử riêng cho `ITS_TEST_DB_URL`, `ITS_TEST_DB_DRIVER`, `ITS_TEST_DB_USERNAME`, `ITS_TEST_DB_PASSWORD`. Chạy `./mvnw verify`. Profile test tạo và xóa schema nên phải dùng DB có thể bỏ.
3. Trong `frontend/`, đặt `NEXT_PUBLIC_API_URL` rồi chạy `npm ci`, `npx tsc --noEmit`, `npm run lint` và `npm run build`. Dùng `npm start` để thử bản đã build. API cần cho phép đúng origin của Web Admin.
4. Trong `mobile-android/`, dùng `API_BASE_URL=http://10.0.2.2:8080/api/v1/` cho emulator hoặc địa chỉ staging dành cho thiết bị. Chạy `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease`. Windows dùng `.\mvnw.cmd` và `.\gradlew.bat`.

## APK bàn giao

- CI tạo APK debug đã ký bằng khóa debug và APK release chưa ký. APK debug trong CI trỏ tới API local của emulator.
- Đặt `RELEASE_API_BASE_URL` thành URL HTTPS có dấu `/` cuối và trỏ tới đúng backend cùng bản phát hành.
- Khi ký release, nạp đủ `ITS_RELEASE_STORE_FILE`, `ITS_RELEASE_STORE_PASSWORD`, `ITS_RELEASE_KEY_ALIAS` và `ITS_RELEASE_KEY_PASSWORD` từ kho bí mật của nhóm. `ITS_RELEASE_STORE_FILE` trỏ đến keystore được nhóm quản lý. Cần dùng cùng khóa cho các bản cập nhật kế tiếp.
- Chạy `./gradlew :app:assembleRelease`. Dùng `apksigner verify --verbose --print-certs app-release.apk` trên APK đã ký. Kiểm tra fingerprint chứng chỉ, SHA của commit và SHA-256 của APK trước khi phân phối.

## Sao lưu, migration và cập nhật cloud

1. Giữ PR mở cho đến khi CI xanh và người phụ trách xác nhận cửa sổ cập nhật. Giữ một phiên bản triển khai trước đó của API và Web để có thể khôi phục.
2. Sao lưu Neon qua endpoint trực tiếp với TLS xác minh chứng chỉ. Dùng `pg_dump` cùng hoặc mới hơn phiên bản PostgreSQL trên Neon, lấy thông tin xác thực qua cơ chế bảo mật của libpq, và đặt `PGOPTIONS=-c default_transaction_read_only=on`. Lưu bản sao ngoài Git. Khôi phục bằng `pg_restore` vào DB riêng.
3. Trên bản sao, giữ seed và bootstrap tắt. Nếu DB đang có schema V1 và chưa có `flyway_schema_history`, đặt `DB_BASELINE_EXISTING_SCHEMA=true` cho lần chạy đầu. Xác nhận readiness `UP`, Flyway ghi V1, số dòng và dữ liệu nghiệp vụ được giữ nguyên. Tắt biến baseline và khởi động lại để kiểm tra lần hai.
4. Sau khi được duyệt triển khai, đổi mật khẩu từng tài khoản demo cần giữ bằng mục cài đặt tài khoản trên Web hoặc `POST /api/v1/auth/change-password`. Vô hiệu hóa các tài khoản mẫu không dùng trong mục quản lý người dùng. Kiểm tra mật khẩu cũ bị từ chối. Đổi `JWT_SECRET` trên Render để hủy phiên đã phát hành và yêu cầu đăng nhập lại.
5. Áp dụng các biến đã xác minh trên Render, giữ seed và bootstrap tắt. Điều phối bản Vercel dùng SSE qua header cùng bản Render. Chỉ phân phối Android sau khi API mới trả readiness `UP`. Firebase tiếp tục dẫn đến URL Web và API tương ứng.
6. Nếu readiness, đăng nhập hoặc nghiệp vụ chính lỗi, dừng rollout và quay về các bản API/Web đã ghi nhận. Giữ nguyên bản sao lưu để đối chiếu. Việc khôi phục dữ liệu live và phát hành lại APK cần quyết định riêng của chủ hệ thống.

## Kiểm tra sau triển khai trên dữ liệu demo

1. Đăng nhập khách trên Android. Chọn xe còn pin, giữ xe và đóng/mở app. Lượt giữ và thời gian còn lại phải được khôi phục.
2. Chụp QR, chọn ảnh hoặc nhập mã xe. Xác nhận mở khóa, mô phỏng di chuyển và kết thúc chuyến. Android phải hiển thị số tiền còn phải trả từ API. Trên Web Admin, đối chiếu mã chuyến, trạng thái xe và cước. Sau khi trả tiền mặt mô phỏng, chuyến phải hoàn tất.
3. Thử mất mạng ở màn hình bản đồ và trong lúc kiểm tra thanh toán. Sau khi có mạng, thử tải lại. Ứng dụng phải giữ trạng thái chuyến và chỉ báo thành công khi API đã xác nhận.
4. Nếu bật VNPay Sandbox, cấu hình thông tin xác thực hợp lệ qua `VNPAY_TMN_CODE` và `VNPAY_HASH_SECRET`, đặt `VNPAY_PAY_URL` và `VNPAY_RETURN_URL`, đăng ký IPN trỏ tới HTTPS staging `/api/v1/payments/vnpay-ipn`, rồi đặt `VNPAY_ENABLED=true` và khởi động lại backend. Thử giao dịch thành công, hủy ở phía cổng thanh toán và kiểm tra lại sau khi IPN đến. Chuyến chỉ hoàn tất sau khi backend nhận giao dịch hợp lệ. Dùng [đặc tả VNPay Sandbox](https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html) để đối chiếu.
5. Với liên kết VNPay hết hạn mà giao dịch vẫn chờ, quản trị viên đối chiếu mã giao dịch với cổng thanh toán. Nếu phải cập nhật thủ công, dùng `PATCH /api/v1/payments/{id}/status` với kết quả đã đối chiếu và ghi rõ lý do. Ứng dụng chỉ cho tạo giao dịch mới khi khoản cũ đã được xử lý.
