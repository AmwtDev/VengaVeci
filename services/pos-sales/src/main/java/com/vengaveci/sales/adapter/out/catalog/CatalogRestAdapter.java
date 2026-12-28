package com.vengaveci.sales.adapter.out.catalog;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.vengaveci.sales.application.exception.CatalogUnavailableException;
import com.vengaveci.sales.application.port.out.CatalogPrices;

/**
 * Reads products from Visual Catalog with the caller's own token, so the catalog applies its tenant and role
 * rules: a product of another tenant answers 403 or 404 and counts as absent. Any other failure, or no answer
 * within the timeout, makes the sale fail with 503 instead of guessing a price.
 */
@Component
class CatalogRestAdapter implements CatalogPrices {

	private final RestClient client;

	CatalogRestAdapter(
			@Value("${sales.catalog.base-url}") String baseUrl,
			@Value("${sales.catalog.timeout:2s}") Duration timeout) {
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(timeout).build());
		requestFactory.setReadTimeout(timeout);
		this.client = RestClient.builder()
				.baseUrl(baseUrl)
				.requestFactory(requestFactory)
				.build();
	}

	@Override
	public Map<UUID, CatalogProduct> find(String bearerToken, Collection<UUID> productIds) {
		Map<UUID, CatalogProduct> products = new LinkedHashMap<>();
		for (UUID productId : productIds) {
			ProductBody body;
			try {
				body = client.get()
						.uri("/api/v1/catalog/products/{productId}", productId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
						.retrieve()
						.body(ProductBody.class);
			} catch (RestClientResponseException exception) {
				HttpStatus status = HttpStatus.resolve(exception.getStatusCode().value());
				if (status == HttpStatus.NOT_FOUND || status == HttpStatus.FORBIDDEN) {
					continue;
				}
				throw new CatalogUnavailableException(exception);
			} catch (RestClientException exception) {
				throw new CatalogUnavailableException(exception);
			}
			if (body == null || body.priceCents() == null || !productId.toString().equals(body.productId())) {
				throw new CatalogUnavailableException();
			}
			products.put(productId, new CatalogProduct(
					productId, body.name(), body.priceCents(), "PUBLISHED".equals(body.status())));
		}
		return products;
	}

	/** The fields of the catalog's Product schema that a sale needs. */
	record ProductBody(String productId, String name, Long priceCents, String status) {
	}
}
