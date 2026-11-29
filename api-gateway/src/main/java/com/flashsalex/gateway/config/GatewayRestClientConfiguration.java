package com.flashsalex.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class GatewayRestClientConfiguration {

    @Bean
    RestClient gatewayRestClient(RestClient.Builder builder) {
        return builder.build();
    }
}
