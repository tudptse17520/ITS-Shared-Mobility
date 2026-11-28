package vn.edu.ut.its;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import vn.edu.ut.its.config.DataSeeder;
import vn.edu.ut.its.repository.UserRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = "its.demo.seed=true")
@ActiveProfiles("test")
@DirtiesContext
class ItsSharedMobilityApplicationTests {

    @Autowired
    private DataSeeder seeder;

    @Autowired
    private UserRepository users;

    @Test
    void seedingAgainPreservesChangesToExistingData() {
        var user = users.findByUsername("user").orElseThrow();
        user.setFullName("Khách đã cập nhật hồ sơ");
        users.save(user);
        long userCount = users.count();

        seeder.run();

        assertEquals(userCount, users.count());
        assertEquals(user.getFullName(), users.findById(user.getId()).orElseThrow().getFullName());
    }

}
