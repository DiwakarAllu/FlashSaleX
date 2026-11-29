package com.flashsalex.checkout;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class CheckoutSvcApplication {

	public static void main(String[] args) {
		SpringApplication.run(CheckoutSvcApplication.class, args);
	}

}
