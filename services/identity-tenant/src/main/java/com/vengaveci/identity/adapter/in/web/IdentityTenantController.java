package com.vengaveci.identity.adapter.in.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.vengaveci.identity.application.port.out.KeycloakAdminPort.OwnerIdentity;
import com.vengaveci.identity.application.usecase.CreateTenantUseCase;
import com.vengaveci.identity.application.usecase.GetCurrentIdentityUseCase;
import com.vengaveci.identity.application.usecase.GetTenantUseCase;
import com.vengaveci.identity.application.usecase.InviteOwnerUseCase;
import com.vengaveci.identity.domain.Membership;
import com.vengaveci.identity.domain.Tenant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1")
public class IdentityTenantController {

	private final CreateTenantUseCase createTenant;
	private final InviteOwnerUseCase inviteOwner;
	private final GetTenantUseCase getTenant;
	private final GetCurrentIdentityUseCase getCurrentIdentity;

	public IdentityTenantController(
			CreateTenantUseCase createTenant,
			InviteOwnerUseCase inviteOwner,
			GetTenantUseCase getTenant,
			GetCurrentIdentityUseCase getCurrentIdentity) {
		this.createTenant = createTenant;
		this.inviteOwner = inviteOwner;
		this.getTenant = getTenant;
		this.getCurrentIdentity = getCurrentIdentity;
	}

	@PostMapping("/tenants")
	@PreAuthorize("hasRole('ADMIN_SAAS')")
	@ResponseStatus(HttpStatus.CREATED)
	public TenantResponse createTenant(@Valid @RequestBody CreateTenantRequest request) {
		return TenantResponse.from(createTenant.execute(request.name()));
	}

	@PostMapping("/tenants/{tenantId}/owner-invitations")
	@PreAuthorize("hasRole('ADMIN_SAAS')")
	@ResponseStatus(HttpStatus.CREATED)
	public OwnerInvitationResponse inviteOwner(
			@PathVariable UUID tenantId,
			@Valid @RequestBody OwnerInvitationRequest request) {
		Membership membership = inviteOwner.execute(
				tenantId,
				new OwnerIdentity(request.email(), request.firstName(), request.lastName()));
		return new OwnerInvitationResponse(
				membership.userId(),
				membership.tenantId(),
				membership.role().name(),
				"Owner provisioned; invitation delivery pending (SMTP).");
	}

	@GetMapping("/tenants/{tenantId}")
	@PreAuthorize("@tenantAccess.canRead(#p0, authentication)")
	public TenantResponse getTenant(@PathVariable UUID tenantId) {
		return TenantResponse.from(getTenant.execute(tenantId));
	}

	@GetMapping("/auth/me")
	public CurrentIdentityResponse currentIdentity(@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = UUID.fromString(jwt.getClaimAsString("tenant_id"));
		Membership membership = getCurrentIdentity.execute(jwt.getSubject(), tenantId);
		return new CurrentIdentityResponse(
				jwt.getSubject(),
				tenantId,
				realmRoles(jwt),
				MembershipResponse.from(membership));
	}

	private static List<String> realmRoles(Jwt jwt) {
		Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
		if (realmAccess == null || !(realmAccess.get("roles") instanceof List<?> roles)) {
			return List.of();
		}
		return roles.stream()
				.filter(String.class::isInstance)
				.map(String.class::cast)
				.toList();
	}

	public record CreateTenantRequest(
			@NotBlank @Size(max = 120) String name) {
	}

	public record OwnerInvitationRequest(
			@NotBlank @Email @Size(max = 255) String email,
			@NotBlank @Size(max = 100) String firstName,
			@NotBlank @Size(max = 100) String lastName) {
	}

	public record TenantResponse(
			UUID id,
			String name,
			String status) {

		static TenantResponse from(Tenant tenant) {
			return new TenantResponse(tenant.id(), tenant.name(), tenant.status().name());
		}
	}

	public record OwnerInvitationResponse(
			String userId,
			UUID tenantId,
			String role,
			String note) {
	}

	public record CurrentIdentityResponse(
			String sub,
			@JsonProperty("tenant_id") UUID tenantId,
			List<String> roles,
			MembershipResponse membership) {
	}

	public record MembershipResponse(
			String userId,
			UUID tenantId,
			String role,
			String status) {

		static MembershipResponse from(Membership membership) {
			return new MembershipResponse(
					membership.userId(),
					membership.tenantId(),
					membership.role().name(),
					membership.status().name());
		}
	}
}
