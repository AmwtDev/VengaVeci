package com.vengaveci.store.application.port.out;

import com.vengaveci.store.domain.StoreAccessAudit;

public interface StoreAccessAuditRepository {

	void insert(StoreAccessAudit audit);
}
