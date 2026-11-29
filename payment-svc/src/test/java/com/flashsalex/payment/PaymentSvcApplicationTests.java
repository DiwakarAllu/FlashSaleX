package com.flashsalex.payment;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class PaymentSvcApplicationTests {

	@Test
	void contextLoads() {
	}

}
