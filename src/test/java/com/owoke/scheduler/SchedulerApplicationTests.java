package com.owoke.scheduler;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "scheduler.telegram.token=test-token",
        "spring.datasource.url=jdbc:sqlite:target/test-scheduler.db",
        "scheduler.telegram.polling-enabled=false",
        "scheduler.reminders.enabled=false"
})
class SchedulerApplicationTests {

	@Test
	void contextLoads() {
	}

}
