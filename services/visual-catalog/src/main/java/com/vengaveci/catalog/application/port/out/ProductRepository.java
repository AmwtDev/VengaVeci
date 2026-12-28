package com.vengaveci.catalog.application.port.out;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.catalog.domain.Product;
import com.vengaveci.catalog.domain.ProductStatus;

public interface ProductRepository {

	Product save(Product product);

	Optional<Product> findById(UUID productId);

	/** Products of one tenant only, ordered by name; {@code null} filters are ignored. */
	List<Product> findByTenant(UUID tenantId, ProductStatus status, String categoryCode);

	boolean existsByTenantAndName(UUID tenantId, String name, UUID excludedProductId);

	boolean existsByTenantAndTemplate(UUID tenantId, UUID templateId);
}
