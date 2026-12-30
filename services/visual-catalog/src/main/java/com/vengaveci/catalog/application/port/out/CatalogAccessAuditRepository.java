package com.vengaveci.catalog.application.port.out;

import com.vengaveci.catalog.domain.CatalogAccessAudit;

public interface CatalogAccessAuditRepository {

	void insert(CatalogAccessAudit audit);
}
