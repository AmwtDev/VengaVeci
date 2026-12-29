package com.vengaveci.storefront.domain;

import java.util.UUID;

/** One rescue basket in an order, with the title and price it was published with. */
public record OrderItem(int lineNumber, UUID promotionId, String title, long priceCents) {
}
