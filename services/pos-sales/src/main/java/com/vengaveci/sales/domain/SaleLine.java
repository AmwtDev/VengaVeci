package com.vengaveci.sales.domain;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** One sold product, priced by the catalog at the time of the sale. */
public record SaleLine(UUID productId, String productName, BigDecimal quantity, long unitPriceCents,
		long lineTotalCents) {

	public SaleLine {
		Objects.requireNonNull(productId, "productId");
		Objects.requireNonNull(productName, "productName");
		quantity = Quantities.lineQuantity(quantity);
		if (unitPriceCents < 0 || lineTotalCents < 0) {
			throw new IllegalArgumentException("Amounts cannot be negative.");
		}
	}

	public static SaleLine priced(UUID productId, String productName, BigDecimal quantity, long unitPriceCents) {
		BigDecimal normalized = Quantities.lineQuantity(quantity);
		return new SaleLine(productId, productName, normalized, unitPriceCents,
				Quantities.lineTotalCents(normalized, unitPriceCents));
	}
}
