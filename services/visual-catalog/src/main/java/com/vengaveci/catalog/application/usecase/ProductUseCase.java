package com.vengaveci.catalog.application.usecase;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.catalog.application.exception.InvalidRequestException;
import com.vengaveci.catalog.application.exception.ProductAccessDeniedException;
import com.vengaveci.catalog.application.exception.ProductAlreadyExistsException;
import com.vengaveci.catalog.application.exception.ProductNotFoundException;
import com.vengaveci.catalog.application.exception.ReferenceNotFoundException;
import com.vengaveci.catalog.application.policy.CatalogAccessPolicy;
import com.vengaveci.catalog.application.port.out.CatalogChangePublisher;
import com.vengaveci.catalog.application.port.out.CatalogChangePublisher.Change;
import com.vengaveci.catalog.application.port.out.CatalogReferenceRepository;
import com.vengaveci.catalog.application.port.out.ProductRepository;
import com.vengaveci.catalog.domain.CatalogOperation;
import com.vengaveci.catalog.domain.Product;
import com.vengaveci.catalog.domain.ProductPatch;
import com.vengaveci.catalog.domain.ProductStatus;
import com.vengaveci.catalog.domain.ProductTemplate;
import com.vengaveci.catalog.domain.UnitOfMeasure;

@Service
public class ProductUseCase {

	private final ProductRepository products;
	private final CatalogReferenceRepository references;
	private final CatalogChangePublisher changes;

	public ProductUseCase(ProductRepository products, CatalogReferenceRepository references,
			CatalogChangePublisher changes) {
		this.products = products;
		this.references = references;
		this.changes = changes;
	}

	@Transactional
	public Product create(UUID tenantId, NewProduct request) {
		String categoryCode = request.categoryCode();
		String name = request.name();
		String description = request.description();
		UnitOfMeasure unitOfMeasure = request.unitOfMeasure();
		if (request.templateId() != null) {
			ProductTemplate template = references.findTemplate(request.templateId())
					.orElseThrow(() -> new ReferenceNotFoundException("templateId"));
			if (products.existsByTenantAndTemplate(tenantId, template.id())) {
				throw new ProductAlreadyExistsException();
			}
			categoryCode = categoryCode == null ? template.categoryCode() : categoryCode;
			name = name == null ? template.name() : name;
			description = description == null ? template.description() : description;
			unitOfMeasure = unitOfMeasure == null ? template.unitOfMeasure() : unitOfMeasure;
		}
		List<String> missing = new ArrayList<>();
		if (categoryCode == null) {
			missing.add("categoryCode");
		}
		if (name == null) {
			missing.add("name");
		}
		if (unitOfMeasure == null) {
			missing.add("unitOfMeasure");
		}
		if (!missing.isEmpty()) {
			throw new InvalidRequestException(missing);
		}
		requireCategory(categoryCode);
		if (products.existsByTenantAndName(tenantId, name, null)) {
			throw new ProductAlreadyExistsException();
		}
		return products.save(Product.create(
				tenantId,
				request.templateId(),
				categoryCode,
				name,
				description,
				unitOfMeasure,
				request.priceCents()));
	}

	@Transactional(readOnly = true)
	public List<Product> list(UUID tenantId, ProductStatus status, String categoryCode) {
		return products.findByTenant(tenantId, status, categoryCode);
	}

	@Transactional(readOnly = true)
	public Product get(UUID productId, UUID tenantId) {
		return productForTenant(productId, tenantId, CatalogOperation.READ_PRODUCT);
	}

	@Transactional
	public Product update(UUID productId, UUID tenantId, ProductPatch patch) {
		Product product = productForTenant(productId, tenantId, CatalogOperation.UPDATE_PRODUCT);
		if (patch.categoryCode() != null) {
			requireCategory(patch.categoryCode());
		}
		if (patch.name() != null && products.existsByTenantAndName(tenantId, patch.name(), productId)) {
			throw new ProductAlreadyExistsException();
		}
		Product saved = products.save(product.update(patch));
		// Only a product on sale reaches the POS terminals.
		if (saved.status() == ProductStatus.PUBLISHED && (saved.priceCents() != product.priceCents()
				|| !saved.name().equals(product.name()) || saved.unitOfMeasure() != product.unitOfMeasure())) {
			changes.productChanged(saved, Change.PRODUCT_UPDATED);
		}
		return saved;
	}

	@Transactional
	public Product publish(UUID productId, UUID tenantId) {
		Product saved = products.save(
				productForTenant(productId, tenantId, CatalogOperation.PUBLISH_PRODUCT).publish());
		changes.productChanged(saved, Change.PRODUCT_PUBLISHED);
		return saved;
	}

	@Transactional
	public Product withdraw(UUID productId, UUID tenantId) {
		Product saved = products.save(
				productForTenant(productId, tenantId, CatalogOperation.WITHDRAW_PRODUCT).withdraw());
		changes.productChanged(saved, Change.PRODUCT_WITHDRAWN);
		return saved;
	}

	private void requireCategory(String categoryCode) {
		if (!references.categoryExists(categoryCode)) {
			throw new ReferenceNotFoundException("categoryCode");
		}
	}

	private Product productForTenant(UUID productId, UUID tenantId, CatalogOperation operation) {
		Product product = products.findById(productId).orElseThrow(ProductNotFoundException::new);
		if (!CatalogAccessPolicy.belongsToTenant(product, tenantId)) {
			throw new ProductAccessDeniedException(productId, tenantId, product.tenantId(), operation);
		}
		return product;
	}
}
