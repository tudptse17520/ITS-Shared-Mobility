package vn.edu.ut.its.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.ut.its.constant.Role;
import vn.edu.ut.its.constant.UserStatus;
import vn.edu.ut.its.entity.User;
import vn.edu.ut.its.repository.UserRepository;

import java.nio.charset.StandardCharsets;

@Component
@ConditionalOnProperty(prefix = "its.bootstrap.admin", name = "enabled", havingValue = "true")
public class AdminBootstrap implements CommandLineRunner {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String password;
    private final String phone;

    public AdminBootstrap(UserRepository users, PasswordEncoder passwordEncoder,
                          @Value("${its.bootstrap.admin.username}") String username,
                          @Value("${its.bootstrap.admin.password}") String password,
                          @Value("${its.bootstrap.admin.phone}") String phone) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.username = username.trim();
        this.password = password;
        this.phone = phone.trim();
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (users.existsByRole(Role.ADMIN)) {
            return;
        }
        if (username.length() < 3 || username.length() > 50 || !phone.matches("[0-9+]{8,20}")
                || password.isBlank() || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("Cấu hình tên đăng nhập, số điện thoại và mật khẩu khởi tạo admin hợp lệ.");
        }
        if (users.existsByUsername(username) || users.existsByPhoneNumber(phone)) {
            throw new IllegalStateException("Thông tin tài khoản khởi tạo admin trùng với tài khoản hiện có.");
        }
        users.save(User.builder()
                .username(username)
                .password(passwordEncoder.encode(password))
                .phoneNumber(phone)
                .fullName("Quản trị hệ thống")
                .role(Role.ADMIN)
                .status(UserStatus.ACTIVE)
                .build());
    }
}
