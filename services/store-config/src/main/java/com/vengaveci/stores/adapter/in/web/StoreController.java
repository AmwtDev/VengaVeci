package com.vengaveci.stores.adapter.in.web;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.stores.application.usecase.ActivateStoreUseCase;
import com.vengaveci.stores.application.usecase.CreateStoreUseCase;
import com.vengaveci.stores.application.usecase.GetStoreUseCase;
import com.vengaveci.stores.application.usecase.UpdateStoreUseCase;
import com.vengaveci.stores.domain.OpeningHour;
import com.vengaveci.stores.domain.Store;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1/stores")
@PreAuthorize("hasRole('OWNER') and @tenantClaimAuthorization.hasTenant(authentication)")
public class StoreController {

	private final CreateStoreUseCase createStore;
	private final GetStoreUseCase getStore;
	private final UpdateStoreUseCase updateStore;
	private final ActivateStoreUseCase activateStore;

	public StoreController(
			CreateStoreUseCase createStore,
			GetStoreUseCase getStore,
			UpdateStoreUseCase updateStore,
			ActivateStoreUseCase activateStore) {
		this.createStore = createStore;
		this.getStore = getStore;
		this.updateStore = updateStore;
		this.activateStore = activateStore;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public StoreResponse createStore(
			@Valid @RequestBody StoreRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		return StoreResponse.from(createStore.execute(
				jwt.getSubject(),
				jwt.getClaimAsString("tenant_id"),
				request.commercialName(),
				request.city(),
				request.neighborhood(),
				toDomainHours(request.openingHours()),
				request.pickupEnabled()));
	}

	@GetMapping("/{storeId}")
	public StoreResponse getStore(
			@PathVariable UUID storeId,
			@AuthenticationPrincipal Jwt jwt) {
		return StoreResponse.from(getStore.execute(storeId, jwt.getClaimAsString("tenant_id")));
	}

	@PutMapping("/{storeId}")
	public StoreResponse updateStore(
			@PathVariable UUID storeId,
			@Valid @RequestBody StoreRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		return StoreResponse.from(updateStore.execute(
				storeId,
				jwt.getClaimAsString("tenant_id"),
				request.commercialName(),
				request.city(),
				request.neighborhood(),
				toDomainHours(request.openingHours()),
				request.pickupEnabled()));
	}

	@PostMapping("/{storeId}/activate")
	public StoreResponse activateStore(
			@PathVariable UUID storeId,
			@AuthenticationPrincipal Jwt jwt) {
		return StoreResponse.from(activateStore.execute(storeId, jwt.getClaimAsString("tenant_id")));
	}

	private static List<OpeningHour> toDomainHours(List<OpeningHourRequest> openingHours) {
		return openingHours.stream()
				.map(hour -> new OpeningHour(hour.dayOfWeek(), hour.opensAt(), hour.closesAt()))
				.toList();
	}

	public record StoreRequest(
			@NotBlank @Size(max = 120) String commercialName,
			@NotBlank @Size(max = 100) String city,
			@NotBlank @Size(max = 100) String neighborhood,
			@NotNull List<@NotNull @Valid OpeningHourRequest> openingHours,
			@NotNull Boolean pickupEnabled) {
	}

	public record OpeningHourRequest(
			@NotNull DayOfWeek dayOfWeek,
			@NotNull LocalTime opensAt,
			@NotNull LocalTime closesAt) {
	}

	public record StoreResponse(
			UUID id,
			String commercialName,
			String city,
			String neighborhood,
			List<OpeningHourResponse> openingHours,
			boolean pickupEnabled,
			String status,
			Instant createdAt,
			Instant updatedAt) {

		static StoreResponse from(Store store) {
			return new StoreResponse(
					store.id(),
					store.commercialName(),
					store.city(),
					store.neighborhood(),
					store.openingHours().stream()
							.map(hour -> new OpeningHourResponse(
									hour.dayOfWeek(),
									hour.opensAt(),
									hour.closesAt()))
							.toList(),
					store.pickupEnabled(),
					store.status().name(),
					store.createdAt(),
					store.updatedAt());
		}
	}

	public record OpeningHourResponse(
			DayOfWeek dayOfWeek,
			LocalTime opensAt,
			LocalTime closesAt) {
	}
}
