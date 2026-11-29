package vn.edu.ut.its;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.ApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.edu.ut.its.config.AdminBootstrap;
import vn.edu.ut.its.config.DataSeeder;
import vn.edu.ut.its.constant.Role;
import vn.edu.ut.its.repository.UserRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "its.demo.seed=false",
        "its.bootstrap.admin.enabled=true",
        "its.bootstrap.admin.username=handoff-test-admin",
        "its.bootstrap.admin.password=its-admin-test-fixture",
        "its.bootstrap.admin.phone=0900000012"
})
@ActiveProfiles("test")
@DirtiesContext
class DemoSeedDisabledTest {

    @Autowired
    private ApplicationContext application;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder encoder;

    @Test
    void leavesExistingDataAloneWhenDemoSeedingIsDisabled() {
        assertTrue(application.getBeansOfType(DataSeeder.class).isEmpty());
    }

    @Test
    void bootstrapsAdminWithoutDemoDataAndKeepsTheAccountOnRestart() {
        var admin = users.findByUsername("handoff-test-admin").orElseThrow();
        assertEquals(Role.ADMIN, admin.getRole());
        assertTrue(encoder.matches("its-admin-test-fixture", admin.getPassword()));
        application.getBean(AdminBootstrap.class).run();
        assertEquals(1, users.count());
    }
}
