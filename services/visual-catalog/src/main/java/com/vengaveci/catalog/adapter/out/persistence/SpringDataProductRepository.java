package com.vengaveci.catalog.adapter.out.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface SpringDataProductRepository extends JpaRepository<ProductEntity, UUID> {

	List<ProductEntity> findByTenantIdOrderByNameAsc(UUID tenantId);

	boolean existsByTenantIdAndNameIgnoreCase(UUID tenantId, String name);

	boolean existsByTenantIdAndNameIgnoreCaseAndIdNot(UUID tenantId, String name, UUID id);

	boolean existsByTenantIdAndTemplateId(UUID tenantId, UUID templateId);
}
