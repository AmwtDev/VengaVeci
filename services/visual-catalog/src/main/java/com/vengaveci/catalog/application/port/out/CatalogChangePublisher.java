package com.vengaveci.catalog.application.port.out;

import com.vengaveci.catalog.domain.Product;

/**
 * Tells the store's POS terminals that a product on sale changed (requirement 15: MQTT). Delivery is best effort and
 * happens after the change is committed; a terminal still reads the catalog over REST when it starts.
 */
public interface CatalogChangePublisher {

	enum Change {
		PRODUCT_PUBLISHED,
		PRODUCT_UPDATED,
		PRODUCT_WITHDRAWN
	}

	void productChanged(Product product, Change change);
}
