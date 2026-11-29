package vn.edu.ut.its;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@EnableScheduling
public class ItsSharedMobilityApplication {

	public static void main(String[] args) {
		// PostgreSQL 18 rejects the legacy Windows JVM alias for this zone.
		if ("Asia/Saigon".equals(TimeZone.getDefault().getID())) {
			TimeZone.setDefault(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
		}
		SpringApplication.run(ItsSharedMobilityApplication.class, args);
	}

}
