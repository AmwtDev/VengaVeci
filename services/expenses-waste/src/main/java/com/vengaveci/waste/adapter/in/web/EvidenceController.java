package com.vengaveci.waste.adapter.in.web;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.waste.application.port.out.EvidenceStorage;
import com.vengaveci.waste.application.usecase.EvidenceUseCase;
import com.vengaveci.waste.domain.Evidence;
import com.vengaveci.waste.domain.EvidenceStatus;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Evidence photographs of a waste record (AM-68). The tenant always comes from the verified token. */
@RestController
@RequestMapping("/api/v1/waste/{wasteId}/evidence")
public class EvidenceController {

	private final EvidenceUseCase evidence;
	private final CallerTenantResolver callerTenant;

	public EvidenceController(EvidenceUseCase evidence, CallerTenantResolver callerTenant) {
		this.evidence = evidence;
		this.callerTenant = callerTenant;
	}

	@PostMapping
	@PreAuthorize("@wasteAccess.permits(authentication, 'RECORD_WASTE')")
	public ResponseEntity<EvidenceUploadResponse> requestUpload(
			@PathVariable String wasteId,
			@Valid @RequestBody CreateEvidenceRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		EvidenceUseCase.UploadTicket ticket = evidence.requestUpload(
				tenantId,
				RequestValues.uuid(wasteId, "wasteId"),
				request.contentType(),
				request.sizeBytes());
		return ResponseEntity.status(HttpStatus.CREATED).body(new EvidenceUploadResponse(
				ticket.evidence().id().toString(),
				ticket.evidence().status(),
				ticket.upload().url(),
				"PUT",
				ticket.upload().headers(),
				ticket.upload().expiresAt()));
	}

	@PostMapping("/{evidenceId}/confirmation")
	@PreAuthorize("@wasteAccess.permits(authentication, 'RECORD_WASTE')")
	public EvidenceResponse confirm(
			@PathVariable String wasteId,
			@PathVariable String evidenceId,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		return EvidenceResponse.from(evidence.confirm(
				tenantId,
				RequestValues.uuid(wasteId, "wasteId"),
				RequestValues.uuid(evidenceId, "evidenceId")), null);
	}

	@GetMapping
	@PreAuthorize("@wasteAccess.permits(authentication, 'READ_WASTE')")
	public EvidenceListResponse list(@PathVariable String wasteId, @AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		return new EvidenceListResponse(evidence.list(tenantId, RequestValues.uuid(wasteId, "wasteId")).stream()
				.map(listed -> EvidenceResponse.from(listed.evidence(), listed.download()))
				.toList());
	}

	public record CreateEvidenceRequest(
			@NotNull String contentType,
			@NotNull @Min(1) @Max(Evidence.MAX_SIZE_BYTES) Long sizeBytes) {
	}

	public record EvidenceUploadResponse(
			String evidenceId,
			EvidenceStatus status,
			String uploadUrl,
			String uploadMethod,
			Map<String, String> uploadHeaders,
			Instant expiresAt) {
	}

	public record EvidenceResponse(
			String evidenceId,
			String contentType,
			EvidenceStatus status,
			Long sizeBytes,
			Instant createdAt,
			Instant uploadedAt,
			String downloadUrl,
			Instant downloadExpiresAt) {

		static EvidenceResponse from(Evidence evidence, EvidenceStorage.PresignedUrl download) {
			return new EvidenceResponse(
					evidence.id().toString(),
					evidence.contentType(),
					evidence.status(),
					evidence.sizeBytes(),
					evidence.createdAt(),
					evidence.uploadedAt(),
					download == null ? null : download.url(),
					download == null ? null : download.expiresAt());
		}
	}

	public record EvidenceListResponse(List<EvidenceResponse> items) {
	}
}
