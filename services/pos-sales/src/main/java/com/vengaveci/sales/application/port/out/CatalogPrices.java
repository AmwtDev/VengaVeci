package com.vengaveci.sales.application.port.out;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Reads the tenant's current catalog. The price authority for a sale is the catalog, never the client
 * (02 Synchronous API Specification, section 4).
 */
public interface CatalogPrices {

	/**
	 * Returns the products the caller can see, keyed by product ID. A product of another tenant, or one that does
	 * not exist, is absent. Throws CatalogUnavailableException when the catalog cannot answer.
	 */
	Map<UUID, CatalogProduct> find(String bearerToken, Collection<UUID> productIds);

	record CatalogProduct(UUID productId, String name, long priceCents, boolean published) {
	}
}
