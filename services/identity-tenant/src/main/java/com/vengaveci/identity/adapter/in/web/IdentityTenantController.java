package com.vengaveci.identity.adapter.in.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.identity.application.exception.TenantNameAlreadyExistsException;
import com.vengaveci.identity.application.usecase.CreateTenantUseCase;
import com.vengaveci.identity.domain.Tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1")
public class IdentityTenantController {

	private final CreateTenantUseCase createTenant;

	public IdentityTenantController(CreateTenantUseCase createTenant) {
		this.createTenant = createTenant;
	}

	@PostMapping("/tenants")
	@PreAuthorize("@tenantAccess.canCreateTenant(authentication)")
	public ResponseEntity<TenantResponse> createTenant(
			@Valid @RequestBody CreateTenantRequest request,
			@AuthenticationPrincipal Jwt jwt,
			@RequestAttribute(TenantAuditFilter.CORRELATION_ID_ATTRIBUTE) String correlationId,
			HttpServletRequest servletRequest) {
		CreateTenantUseCase.Result result = createTenant.execute(
				request.name(), jwt.getSubject(), correlationId);
		servletRequest.setAttribute(TenantAuditFilter.AUDIT_RECORDED_ATTRIBUTE, true);
		if (!result.created()) {
			throw new TenantNameAlreadyExistsException();
		}
		return ResponseEntity.status(HttpStatus.CREATED).body(TenantResponse.from(result.tenant()));
	}

	public record CreateTenantRequest(
			@NotBlank @Size(min = 2, max = 100) String name,
			@NotBlank @Email String ownerEmail) {
	}

	public record TenantResponse(
			String tenantId,
			String name,
			String status) {

		static TenantResponse from(Tenant tenant) {
			return new TenantResponse(tenant.id().toString(), tenant.name(), tenant.status().name());
		}
	}
}
