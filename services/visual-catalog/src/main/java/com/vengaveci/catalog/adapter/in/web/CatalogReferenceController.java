package com.vengaveci.catalog.adapter.in.web;

import java.util.List;
import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.catalog.application.usecase.CatalogReferenceUseCase;
import com.vengaveci.catalog.domain.Category;
import com.vengaveci.catalog.domain.ProductTemplate;

/** Global categories and templates. The caller still needs a tenant: only store staff reach the catalog. */
@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogReferenceController {

	private final CatalogReferenceUseCase references;
	private final CallerTenantResolver callerTenant;

	public CatalogReferenceController(CatalogReferenceUseCase references, CallerTenantResolver callerTenant) {
		this.references = references;
		this.callerTenant = callerTenant;
	}

	@GetMapping("/categories")
	@PreAuthorize("@catalogAccess.permits(authentication, 'LIST_CATEGORIES')")
	public CategoryListResponse categories(@AuthenticationPrincipal Jwt jwt) {
		callerTenant.resolve(jwt);
		return new CategoryListResponse(references.categories().stream().map(CategoryResponse::from).toList());
	}

	@GetMapping("/templates")
	@PreAuthorize("@catalogAccess.permits(authentication, 'LIST_TEMPLATES')")
	public TemplateListResponse templates(
			@RequestParam(required = false) String categoryCode,
			@AuthenticationPrincipal Jwt jwt) {
		callerTenant.resolve(jwt);
		return new TemplateListResponse(
				references.templates(RequestValues.categoryCode(categoryCode, "categoryCode")).stream()
						.map(TemplateResponse::from)
						.toList());
	}

	public record CategoryResponse(String code, String name) {

		static CategoryResponse from(Category category) {
			return new CategoryResponse(category.code(), category.name());
		}
	}

	public record CategoryListResponse(List<CategoryResponse> items) {
	}

	public record TemplateResponse(
			String templateId,
			String categoryCode,
			String code,
			String name,
			String description,
			String unitOfMeasure) {

		static TemplateResponse from(ProductTemplate template) {
			UUID id = template.id();
			return new TemplateResponse(
					id.toString(),
					template.categoryCode(),
					template.code(),
					template.name(),
					template.description(),
					template.unitOfMeasure().name());
		}
	}

	public record TemplateListResponse(List<TemplateResponse> items) {
	}
}
