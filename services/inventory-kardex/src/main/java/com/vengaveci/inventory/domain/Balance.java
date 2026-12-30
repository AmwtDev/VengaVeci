package com.vengaveci.inventory.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Current stock of one product. It can go below zero when sales arrive before their receipt. */
public record Balance(UUID productId, BigDecimal onHand, Instant updatedAt) {
}
