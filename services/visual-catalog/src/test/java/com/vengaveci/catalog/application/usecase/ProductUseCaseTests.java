package com.vengaveci.catalog.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.catalog.application.exception.InvalidRequestException;
import com.vengaveci.catalog.application.exception.ProductAccessDeniedException;
import com.vengaveci.catalog.application.exception.ProductAlreadyExistsException;
import com.vengaveci.catalog.application.exception.ProductNotFoundException;
import com.vengaveci.catalog.application.exception.ReferenceNotFoundException;
import com.vengaveci.catalog.application.port.out.CatalogReferenceRepository;
import com.vengaveci.catalog.application.port.out.ProductRepository;
import com.vengaveci.catalog.domain.CatalogOperation;
import com.vengaveci.catalog.domain.Category;
import com.vengaveci.catalog.domain.Product;
import com.vengaveci.catalog.domain.ProductPatch;
import com.vengaveci.catalog.domain.ProductStatus;
import com.vengaveci.catalog.domain.ProductTemplate;
import com.vengaveci.catalog.domain.UnitOfMeasure;

/** Use-case rules without Spring: template defaults, uniqueness, references, and tenant ownership. */
class ProductUseCaseTests {

	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();
	private static final ProductTemplate RICE = new ProductTemplate(
			UUID.randomUUID(), "GROCERIES", "RICE", "Arroz", "Arroz blanco, funda de 1 kg", UnitOfMeasure.PACKAGE);

	private final InMemoryProducts products = new InMemoryProducts();
	private final java.util.List<String> published = new java.util.ArrayList<>();
	private final ProductUseCase useCase = new ProductUseCase(products, new References(),
			(product, change) -> published.add(change + " " + product.name() + " " + product.priceCents()));

	@Test
	void onlyChangesToAProductOnSaleReachThePosTerminals() {
		Product product = useCase.create(TENANT_A, new NewProduct(RICE.id(), null, null, null, null, 125));
		useCase.update(product.id(), TENANT_A, new com.vengaveci.catalog.domain.ProductPatch(null, null, null, null, 120L));
		useCase.publish(product.id(), TENANT_A);
		useCase.update(product.id(), TENANT_A, new com.vengaveci.catalog.domain.ProductPatch(null, null, null, null, 130L));
		useCase.update(product.id(), TENANT_A, new com.vengaveci.catalog.domain.ProductPatch(null, "Otro texto", null, null, null));
		useCase.withdraw(product.id(), TENANT_A);

		assertEquals(java.util.List.of("PRODUCT_PUBLISHED Arroz 120", "PRODUCT_UPDATED Arroz 130",
				"PRODUCT_WITHDRAWN Arroz 130"), published, "A draft change and a description change send nothing.");
	}

	@Test
	void productFromTemplateTakesTheTemplateValuesAndKeepsTheTenantPrice() {
		Product product = useCase.create(TENANT_A, new NewProduct(RICE.id(), null, null, null, null, 125));

		assertEquals(TENANT_A, product.tenantId());
		assertEquals(RICE.id(), product.templateId());
		assertEquals("GROCERIES", product.categoryCode());
		assertEquals("Arroz", product.name());
		assertEquals("Arroz blanco, funda de 1 kg", product.description());
		assertEquals(UnitOfMeasure.PACKAGE, product.unitOfMeasure());
		assertEquals(125, product.priceCents());
		assertEquals(ProductStatus.DRAFT, product.status());
	}

	@Test
	void templateValuesCanBeOverriddenAtCreation() {
		Product product = useCase.create(
				TENANT_A, new NewProduct(RICE.id(), null, "Arroz Flor", null, UnitOfMeasure.KILOGRAM, 110));
		assertEquals("Arroz Flor", product.name());
		assertEquals(UnitOfMeasure.KILOGRAM, product.unitOfMeasure());
	}

	@Test
	void productWithoutTemplateNeedsCategoryNameAndUnit() {
		InvalidRequestException exception = assertThrows(
				InvalidRequestException.class,
				() -> useCase.create(TENANT_A, new NewProduct(null, null, null, null, null, 25)));
		assertEquals(List.of("categoryCode", "name", "unitOfMeasure"), exception.fields());

		Product product = useCase.create(
				TENANT_A, new NewProduct(null, "BAKERY", "Pan de yuca", null, UnitOfMeasure.UNIT, 25));
		assertNull(product.templateId());
		assertNull(product.description());
	}

	@Test
	void unknownTemplateOrCategoryIsAReferenceError() {
		ReferenceNotFoundException template = assertThrows(
				ReferenceNotFoundException.class,
				() -> useCase.create(TENANT_A, new NewProduct(UUID.randomUUID(), null, null, null, null, 25)));
		assertEquals("templateId", template.field());

		ReferenceNotFoundException category = assertThrows(
				ReferenceNotFoundException.class,
				() -> useCase.create(
						TENANT_A, new NewProduct(null, "TOYS", "Trompo", null, UnitOfMeasure.UNIT, 25)));
		assertEquals("categoryCode", category.field());
	}

	@Test
	void aTenantAdoptsATemplateOnceAndNamesAreUniquePerTenantIgnoringCase() {
		useCase.create(TENANT_A, new NewProduct(RICE.id(), null, null, null, null, 125));

		assertThrows(
				ProductAlreadyExistsException.class,
				() -> useCase.create(TENANT_A, new NewProduct(RICE.id(), null, "Otro arroz", null, null, 125)));
		assertThrows(
				ProductAlreadyExistsException.class,
				() -> useCase.create(
						TENANT_A, new NewProduct(null, "GROCERIES", "ARROZ", null, UnitOfMeasure.UNIT, 1)));

		Product otherTenant = useCase.create(TENANT_B, new NewProduct(RICE.id(), null, null, null, null, 130));
		assertEquals(TENANT_B, otherTenant.tenantId());
	}

	@Test
	void renamingToAnotherProductsNameIsAConflictButKeepingItsOwnNameIsNot() {
		Product rice = useCase.create(TENANT_A, new NewProduct(RICE.id(), null, null, null, null, 125));
		Product bread = useCase.create(
				TENANT_A, new NewProduct(null, "BAKERY", "Pan", null, UnitOfMeasure.UNIT, 25));

		assertThrows(
				ProductAlreadyExistsException.class,
				() -> useCase.update(bread.id(), TENANT_A, new ProductPatch("arroz", null, null, null, null)));
		assertEquals(
				"Arroz",
				useCase.update(rice.id(), TENANT_A, new ProductPatch("Arroz", null, null, null, 130L)).name());
		assertThrows(
				ReferenceNotFoundException.class,
				() -> useCase.update(bread.id(), TENANT_A, new ProductPatch(null, null, "TOYS", null, null)));
	}

	@Test
	void anotherTenantsProductIsDeniedWithTheOperationAndBothTenants() {
		Product rice = useCase.create(TENANT_A, new NewProduct(RICE.id(), null, null, null, null, 125));

		ProductAccessDeniedException denied = assertThrows(
				ProductAccessDeniedException.class, () -> useCase.publish(rice.id(), TENANT_B));
		assertEquals(rice.id(), denied.productId());
		assertEquals(TENANT_B, denied.tokenTenantId());
		assertEquals(TENANT_A, denied.resourceTenantId());
		assertEquals(CatalogOperation.PUBLISH_PRODUCT, denied.operation());
		assertEquals(ProductStatus.DRAFT, products.findById(rice.id()).orElseThrow().status());

		assertThrows(ProductNotFoundException.class, () -> useCase.get(UUID.randomUUID(), TENANT_A));
	}

	@Test
	void listingReturnsOnlyTheCallersTenantWithOptionalFilters() {
		Product rice = useCase.create(TENANT_A, new NewProduct(RICE.id(), null, null, null, null, 125));
		useCase.create(TENANT_A, new NewProduct(null, "BAKERY", "Pan", null, UnitOfMeasure.UNIT, 25));
		useCase.create(TENANT_B, new NewProduct(null, "BAKERY", "Pan", null, UnitOfMeasure.UNIT, 30));
		useCase.publish(rice.id(), TENANT_A);

		assertEquals(List.of("Arroz", "Pan"), names(useCase.list(TENANT_A, null, null)));
		assertEquals(List.of("Arroz"), names(useCase.list(TENANT_A, ProductStatus.PUBLISHED, null)));
		assertEquals(List.of("Pan"), names(useCase.list(TENANT_A, null, "BAKERY")));
		assertEquals(List.of("Pan"), names(useCase.list(TENANT_B, null, null)));
	}

	private static List<String> names(List<Product> list) {
		return list.stream().map(Product::name).toList();
	}

	private static final class References implements CatalogReferenceRepository {

		@Override
		public List<Category> findCategories() {
			return List.of(new Category("GROCERIES", "Abarrotes"), new Category("BAKERY", "Panadería"));
		}

		@Override
		public boolean categoryExists(String categoryCode) {
			return findCategories().stream().anyMatch(category -> category.code().equals(categoryCode));
		}

		@Override
		public List<ProductTemplate> findTemplates(String categoryCode) {
			return List.of(RICE);
		}

		@Override
		public Optional<ProductTemplate> findTemplate(UUID templateId) {
			return RICE.id().equals(templateId) ? Optional.of(RICE) : Optional.empty();
		}
	}

	private static final class InMemoryProducts implements ProductRepository {

		private final Map<UUID, Product> rows = new LinkedHashMap<>();

		@Override
		public Product save(Product product) {
			rows.put(product.id(), product);
			return product;
		}

		@Override
		public Optional<Product> findById(UUID productId) {
			return Optional.ofNullable(rows.get(productId));
		}

		@Override
		public List<Product> findByTenant(UUID tenantId, ProductStatus status, String categoryCode) {
			List<Product> result = new ArrayList<>(rows.values().stream()
					.filter(product -> product.tenantId().equals(tenantId))
					.filter(product -> status == null || product.status() == status)
					.filter(product -> categoryCode == null || product.categoryCode().equals(categoryCode))
					.toList());
			result.sort(Comparator.comparing(Product::name));
			return result;
		}

		@Override
		public boolean existsByTenantAndName(UUID tenantId, String name, UUID excludedProductId) {
			return rows.values().stream().anyMatch(product -> product.tenantId().equals(tenantId)
					&& product.name().equalsIgnoreCase(name)
					&& !product.id().equals(excludedProductId));
		}

		@Override
		public boolean existsByTenantAndTemplate(UUID tenantId, UUID templateId) {
			return rows.values().stream().anyMatch(product -> product.tenantId().equals(tenantId)
					&& templateId.equals(product.templateId()));
		}
	}
}
