package com.flashsalex.cdc;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.mongodb.client.MongoClient;

@SpringBootTest(properties = "cdc.enabled=false")
class CdcSvcApplicationTests {

	@MockitoBean
	private MongoClient mongoClient;

	@Test
	void contextLoads() {
	}

}
