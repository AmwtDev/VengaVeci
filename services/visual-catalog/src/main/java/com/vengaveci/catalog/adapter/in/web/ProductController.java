package com.vengaveci.catalog.adapter.in.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.catalog.application.usecase.NewProduct;
import com.vengaveci.catalog.application.usecase.ProductUseCase;
import com.vengaveci.catalog.domain.Product;
import com.vengaveci.catalog.domain.ProductPatch;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Tenant products. The tenant always comes from the verified token; a tenantId in a body is ignored. */
@RestController
@RequestMapping("/api/v1/catalog/products")
public class ProductController {

	private final ProductUseCase productUseCase;
	private final CallerTenantResolver callerTenant;

	public ProductController(ProductUseCase productUseCase, CallerTenantResolver callerTenant) {
		this.productUseCase = productUseCase;
		this.callerTenant = callerTenant;
	}

	@PostMapping
	@PreAuthorize("@catalogAccess.permits(authentication, 'CREATE_PRODUCT')")
	@ResponseStatus(HttpStatus.CREATED)
	public ProductResponse createProduct(
			@Valid @RequestBody CreateProductRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		return ProductResponse.from(productUseCase.create(tenantId, new NewProduct(
				RequestValues.uuid(request.templateId(), "templateId"),
				request.categoryCode(),
				request.name(),
				request.description(),
				RequestValues.unitOfMeasure(request.unitOfMeasure(), "unitOfMeasure"),
				request.priceCents())));
	}

	@GetMapping
	@PreAuthorize("@catalogAccess.permits(authentication, 'LIST_PRODUCTS')")
	public ProductListResponse listProducts(
			@RequestParam(required = false) String status,
			@RequestParam(required = false) String categoryCode,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		return new ProductListResponse(productUseCase.list(
						tenantId,
						RequestValues.status(status, "status"),
						RequestValues.categoryCode(categoryCode, "categoryCode")).stream()
				.map(ProductResponse::from)
				.toList());
	}

	@GetMapping("/{productId}")
	@PreAuthorize("@catalogAccess.permits(authentication, 'READ_PRODUCT')")
	public ProductResponse getProduct(@PathVariable UUID productId, @AuthenticationPrincipal Jwt jwt) {
		return ProductResponse.from(productUseCase.get(productId, callerTenant.resolve(jwt)));
	}

	@PatchMapping("/{productId}")
	@PreAuthorize("@catalogAccess.permits(authentication, 'UPDATE_PRODUCT')")
	public ProductResponse updateProduct(
			@PathVariable UUID productId,
			@Valid @RequestBody UpdateProductRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		return ProductResponse.from(productUseCase.update(productId, tenantId, new ProductPatch(
				request.name(),
				request.description(),
				request.categoryCode(),
				RequestValues.unitOfMeasure(request.unitOfMeasure(), "unitOfMeasure"),
				request.priceCents())));
	}

	@PostMapping("/{productId}/publication")
	@PreAuthorize("@catalogAccess.permits(authentication, 'PUBLISH_PRODUCT')")
	public ProductPublicationResponse publishProduct(
			@PathVariable UUID productId,
			@AuthenticationPrincipal Jwt jwt) {
		return ProductPublicationResponse.from(productUseCase.publish(productId, callerTenant.resolve(jwt)));
	}

	@PostMapping("/{productId}/withdrawal")
	@PreAuthorize("@catalogAccess.permits(authentication, 'WITHDRAW_PRODUCT')")
	public ProductPublicationResponse withdrawProduct(
			@PathVariable UUID productId,
			@AuthenticationPrincipal Jwt jwt) {
		return ProductPublicationResponse.from(productUseCase.withdraw(productId, callerTenant.resolve(jwt)));
	}

	public record CreateProductRequest(
			String templateId,
			@Pattern(regexp = "^[A-Z][A-Z0-9_]{0,39}$") String categoryCode,
			@Size(min = 1, max = 120) @Pattern(regexp = ".*\\S.*") String name,
			@Size(max = 500) String description,
			String unitOfMeasure,
			@NotNull @Min(0) @Max(Product.MAX_PRICE_CENTS) Long priceCents) {
	}

	public record UpdateProductRequest(
			@Size(min = 1, max = 120) @Pattern(regexp = ".*\\S.*") String name,
			@Size(max = 500) String description,
			@Pattern(regexp = "^[A-Z][A-Z0-9_]{0,39}$") String categoryCode,
			String unitOfMeasure,
			@Min(0) @Max(Product.MAX_PRICE_CENTS) Long priceCents) {
	}

	public record ProductResponse(
			String productId,
			String tenantId,
			String templateId,
			String categoryCode,
			String name,
			String description,
			String unitOfMeasure,
			long priceCents,
			String status,
			Instant createdAt,
			Instant updatedAt) {

		static ProductResponse from(Product product) {
			return new ProductResponse(
					product.id().toString(),
					product.tenantId().toString(),
					product.templateId() == null ? null : product.templateId().toString(),
					product.categoryCode(),
					product.name(),
					product.description(),
					product.unitOfMeasure().name(),
					product.priceCents(),
					product.status().name(),
					product.createdAt(),
					product.updatedAt());
		}
	}

	public record ProductListResponse(List<ProductResponse> items) {
	}

	public record ProductPublicationResponse(String productId, String status) {

		static ProductPublicationResponse from(Product product) {
			return new ProductPublicationResponse(product.id().toString(), product.status().name());
		}
	}
}
