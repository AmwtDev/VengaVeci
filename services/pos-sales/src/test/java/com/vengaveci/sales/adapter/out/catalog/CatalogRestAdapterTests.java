package com.vengaveci.sales.adapter.out.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.vengaveci.sales.application.exception.CatalogUnavailableException;
import com.vengaveci.sales.application.port.out.CatalogPrices.CatalogProduct;

/** The adapter against a stub catalog: token forwarding, absent products, and failures. */
class CatalogRestAdapterTests {

	private final Map<String, Answer> answers = new ConcurrentHashMap<>();
	private final List<String> authorizations = new CopyOnWriteArrayList<>();
	private HttpServer server;
	private CatalogRestAdapter adapter;

	private record Answer(int status, String body, long delayMillis) {
	}

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/api/v1/catalog/products/", this::handle);
		server.start();
		adapter = new CatalogRestAdapter("http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofMillis(500));
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private void handle(HttpExchange exchange) throws IOException {
		authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
		String id = exchange.getRequestURI().getPath().substring("/api/v1/catalog/products/".length());
		Answer answer = answers.getOrDefault(id, new Answer(404, "{\"code\":\"NOT_FOUND\"}", 0));
		try {
			Thread.sleep(answer.delayMillis());
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
		byte[] bytes = answer.body().getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(answer.status(), bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}

	private static String product(UUID id, long price, String status) {
		return "{\"productId\":\"" + id + "\",\"tenantId\":\"t\",\"name\":\"Arroz\",\"priceCents\":" + price
				+ ",\"status\":\"" + status + "\",\"unitOfMeasure\":\"PACKAGE\"}";
	}

	@Test
	void readsPricesWithTheCallersTokenAndSkipsProductsItCannotSee() {
		UUID published = UUID.randomUUID();
		UUID draft = UUID.randomUUID();
		UUID otherTenant = UUID.randomUUID();
		UUID missing = UUID.randomUUID();
		answers.put(published.toString(), new Answer(200, product(published, 125, "PUBLISHED"), 0));
		answers.put(draft.toString(), new Answer(200, product(draft, 90, "DRAFT"), 0));
		answers.put(otherTenant.toString(), new Answer(403, "{\"code\":\"FORBIDDEN\"}", 0));

		Map<UUID, CatalogProduct> found = adapter.find("token-1", List.of(published, draft, otherTenant, missing));

		assertEquals(new CatalogProduct(published, "Arroz", 125, true), found.get(published));
		assertFalse(found.get(draft).published());
		assertFalse(found.containsKey(otherTenant));
		assertFalse(found.containsKey(missing));
		assertTrue(authorizations.stream().allMatch("Bearer token-1"::equals));
	}

	@Test
	void serverErrorsSlowAnswersAndUnexpectedBodiesMakeTheCatalogUnavailable() {
		UUID failing = UUID.randomUUID();
		answers.put(failing.toString(), new Answer(500, "{}", 0));
		assertThrows(CatalogUnavailableException.class, () -> adapter.find("t", List.of(failing)));

		UUID slow = UUID.randomUUID();
		answers.put(slow.toString(), new Answer(200, product(slow, 1, "PUBLISHED"), 1500));
		assertThrows(CatalogUnavailableException.class, () -> adapter.find("t", List.of(slow)));

		UUID wrongId = UUID.randomUUID();
		answers.put(wrongId.toString(), new Answer(200, product(UUID.randomUUID(), 1, "PUBLISHED"), 0));
		assertThrows(CatalogUnavailableException.class, () -> adapter.find("t", List.of(wrongId)));
	}
}
