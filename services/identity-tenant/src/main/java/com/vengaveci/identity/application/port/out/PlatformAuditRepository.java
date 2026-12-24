package com.vengaveci.identity.application.port.out;

import com.vengaveci.identity.domain.PlatformAudit;

public interface PlatformAuditRepository {

	void insert(PlatformAudit audit);
}
