package io.sentinelops.demo.model;

public record Order(Long id, Long productId, int quantity, double total, String status) {
}
