package com.vengaveci.catalog.application.port.out;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.catalog.domain.Category;
import com.vengaveci.catalog.domain.ProductTemplate;

/** Read-only access to the global categories and templates that Flyway manages. */
public interface CatalogReferenceRepository {

	List<Category> findCategories();

	boolean categoryExists(String categoryCode);

	List<ProductTemplate> findTemplates(String categoryCode);

	Optional<ProductTemplate> findTemplate(UUID templateId);
}
