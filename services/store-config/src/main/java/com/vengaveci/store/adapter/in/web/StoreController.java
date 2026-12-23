package com.vengaveci.store.adapter.in.web;

import java.time.Instant;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.store.application.usecase.StoreUseCase;
import com.vengaveci.store.domain.Store;
import com.vengaveci.store.domain.StorePatch;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1/owner/stores")
public class StoreController {

	private final StoreUseCase storeUseCase;
	private final CallerTenantResolver callerTenant;

	public StoreController(StoreUseCase storeUseCase, CallerTenantResolver callerTenant) {
		this.storeUseCase = storeUseCase;
		this.callerTenant = callerTenant;
	}

	@PostMapping
	@PreAuthorize("@storeAccess.permits(authentication, 'CREATE_STORE')")
	@ResponseStatus(HttpStatus.CREATED)
	public StoreResponse createStore(
			@Valid @RequestBody CreateStoreRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		return StoreResponse.from(storeUseCase.create(
				callerTenant.resolve(jwt),
				request.commercialName(),
				request.city(),
				request.neighborhood(),
				request.openingHours(),
				Boolean.TRUE.equals(request.pickupEnabled())));
	}

	@GetMapping("/{storeId}")
	@PreAuthorize("@storeAccess.permits(authentication, 'READ_STORE')")
	public StoreResponse getStore(
			@PathVariable UUID storeId,
			@AuthenticationPrincipal Jwt jwt) {
		return StoreResponse.from(storeUseCase.get(storeId, callerTenant.resolve(jwt)));
	}

	@PatchMapping("/{storeId}")
	@PreAuthorize("@storeAccess.permits(authentication, 'UPDATE_STORE')")
	public StoreResponse updateStore(
			@PathVariable UUID storeId,
			@Valid @RequestBody UpdateStoreRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		return StoreResponse.from(storeUseCase.update(
				storeId,
				callerTenant.resolve(jwt),
				new StorePatch(
						request.commercialName(),
						request.city(),
						request.neighborhood(),
						request.openingHours(),
						request.pickupEnabled())));
	}

	@PostMapping("/{storeId}/activation")
	@PreAuthorize("@storeAccess.permits(authentication, 'ACTIVATE_STORE')")
	public StoreActivationResponse activateStore(
			@PathVariable UUID storeId,
			@AuthenticationPrincipal Jwt jwt) {
		return StoreActivationResponse.from(storeUseCase.activate(storeId, callerTenant.resolve(jwt)));
	}

	public record CreateStoreRequest(
			@NotNull @Size(min = 1, max = 120) String commercialName,
			@NotNull @Size(max = 100) String city,
			@NotNull @Size(max = 100) String neighborhood,
			@NotNull @Size(max = 255) String openingHours,
			Boolean pickupEnabled) {
	}

	public record UpdateStoreRequest(
			@Size(min = 1, max = 120) String commercialName,
			@Size(max = 100) String city,
			@Size(max = 100) String neighborhood,
			@Size(max = 255) String openingHours,
			Boolean pickupEnabled) {
	}

	public record StoreResponse(
			String storeId,
			String tenantId,
			String commercialName,
			String city,
			String neighborhood,
			String openingHours,
			boolean pickupEnabled,
			String status,
			Instant createdAt,
			Instant updatedAt) {

		static StoreResponse from(Store store) {
			return new StoreResponse(
					store.id().toString(),
					store.tenantId().toString(),
					store.commercialName(),
					store.city(),
					store.neighborhood(),
					store.openingHours(),
					store.pickupEnabled(),
					store.status().name(),
					store.createdAt(),
					store.updatedAt());
		}
	}

	public record StoreActivationResponse(String storeId, String status) {

		static StoreActivationResponse from(Store store) {
			return new StoreActivationResponse(store.id().toString(), store.status().name());
		}
	}
}
