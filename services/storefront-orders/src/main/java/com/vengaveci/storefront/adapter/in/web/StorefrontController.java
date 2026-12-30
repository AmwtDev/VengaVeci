package com.vengaveci.storefront.adapter.in.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.storefront.application.usecase.StorefrontUseCase;
import com.vengaveci.storefront.domain.PublishedPromotion;

/** Public portal reads (API spec 3.3): no token needed, and only what a customer may see. */
@RestController
public class StorefrontController {

	private final StorefrontUseCase storefront;

	public StorefrontController(StorefrontUseCase storefront) {
		this.storefront = storefront;
	}

	/** Rescue baskets of the store that are valid now and not taken by another order. */
	@GetMapping("/api/v1/stores/{storeId}/promotions")
	public StorePromotionListResponse promotions(@PathVariable String storeId) {
		return new StorePromotionListResponse(storefront.availablePromotions(RequestValues.uuid(storeId, "storeId"))
				.stream().map(StorePromotionResponse::from).toList());
	}

	public record StorePromotionListResponse(List<StorePromotionResponse> items) {
	}

	public record StorePromotionResponse(
			String promotionId,
			String storeId,
			String title,
			List<StorePromotionItemResponse> items,
			long priceCents,
			Instant validFrom,
			Instant validUntil,
			boolean pickupOnly) {

		static StorePromotionResponse from(PublishedPromotion promotion) {
			return new StorePromotionResponse(
					promotion.promotionId().toString(),
					promotion.storeId().toString(),
					promotion.title(),
					promotion.items().stream()
							.map(item -> new StorePromotionItemResponse(item.productId().toString(), item.quantity()))
							.toList(),
					promotion.priceCents(),
					promotion.validFrom(),
					promotion.validUntil(),
					true);
		}
	}

	public record StorePromotionItemResponse(String productId, BigDecimal quantity) {
	}
}
