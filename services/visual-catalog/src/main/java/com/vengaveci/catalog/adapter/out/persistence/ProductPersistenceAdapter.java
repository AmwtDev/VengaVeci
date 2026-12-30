package com.vengaveci.catalog.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.catalog.application.exception.ProductAlreadyExistsException;
import com.vengaveci.catalog.application.port.out.ProductRepository;
import com.vengaveci.catalog.domain.Product;
import com.vengaveci.catalog.domain.ProductStatus;

@Repository
@Transactional
public class ProductPersistenceAdapter implements ProductRepository {

	private final SpringDataProductRepository repository;

	public ProductPersistenceAdapter(SpringDataProductRepository repository) {
		this.repository = repository;
	}

	@Override
	public Product save(Product product) {
		try {
			// Flush now, so a concurrent duplicate fails here as a conflict and not at commit.
			return repository.saveAndFlush(new ProductEntity(product)).toDomain();
		} catch (DataIntegrityViolationException duplicate) {
			throw new ProductAlreadyExistsException();
		}
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Product> findById(UUID productId) {
		return repository.findById(productId).map(ProductEntity::toDomain);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Product> findByTenant(UUID tenantId, ProductStatus status, String categoryCode) {
		// A store's catalog is small; filtering here keeps the query free of nullable parameters.
		return repository.findByTenantIdOrderByNameAsc(tenantId).stream()
				.map(ProductEntity::toDomain)
				.filter(product -> status == null || product.status() == status)
				.filter(product -> categoryCode == null || product.categoryCode().equals(categoryCode))
				.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public boolean existsByTenantAndName(UUID tenantId, String name, UUID excludedProductId) {
		return excludedProductId == null
				? repository.existsByTenantIdAndNameIgnoreCase(tenantId, name)
				: repository.existsByTenantIdAndNameIgnoreCaseAndIdNot(tenantId, name, excludedProductId);
	}

	@Override
	@Transactional(readOnly = true)
	public boolean existsByTenantAndTemplate(UUID tenantId, UUID templateId) {
		return repository.existsByTenantIdAndTemplateId(tenantId, templateId);
	}
}
