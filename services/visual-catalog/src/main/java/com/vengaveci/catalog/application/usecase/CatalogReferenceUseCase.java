package com.vengaveci.catalog.application.usecase;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.catalog.application.port.out.CatalogReferenceRepository;
import com.vengaveci.catalog.domain.Category;
import com.vengaveci.catalog.domain.ProductTemplate;

@Service
public class CatalogReferenceUseCase {

	private final CatalogReferenceRepository references;

	public CatalogReferenceUseCase(CatalogReferenceRepository references) {
		this.references = references;
	}

	@Transactional(readOnly = true)
	public List<Category> categories() {
		return references.findCategories();
	}

	@Transactional(readOnly = true)
	public List<ProductTemplate> templates(String categoryCode) {
		return references.findTemplates(categoryCode);
	}
}
