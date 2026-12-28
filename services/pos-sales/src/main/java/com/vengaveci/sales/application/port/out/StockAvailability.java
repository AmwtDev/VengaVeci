package com.vengaveci.sales.application.port.out;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Asks Inventory whether the tenant has enough stock (AM-51). The answer only informs the POS: a sale is
 * recorded whatever it says, and when Inventory does not answer the result is UNKNOWN instead of an error.
 */
public interface StockAvailability {

	Result check(String bearerToken, List<Item> items);

	record Item(UUID productId, BigDecimal quantity) {
	}

	enum Source {
		INVENTORY,
		FALLBACK
	}

	enum Status {
		AVAILABLE,
		INSUFFICIENT,
		UNKNOWN
	}

	record ItemAvailability(UUID productId, BigDecimal onHand, Status status) {
	}

	record Result(Source source, List<ItemAvailability> items) {

		public Result {
			items = List.copyOf(items);
		}
	}
}
