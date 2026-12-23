package io.sentinelops.demo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * SentinelOps sample e-commerce microservice emitting Prometheus metrics,
 * structured logs, and controllable fault-injection endpoints.
 */
@SpringBootApplication
public class DemoEcommerceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DemoEcommerceApplication.class, args);
    }
}
