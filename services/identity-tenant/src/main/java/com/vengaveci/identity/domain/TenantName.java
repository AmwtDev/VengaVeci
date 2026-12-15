package com.vengaveci.identity.domain;

import java.util.Locale;

public record TenantName(String value) {

	public TenantName {
		if (value == null) {
			throw new IllegalArgumentException("Tenant name is required.");
		}
		value = value.trim();
		if (value.length() < 2 || value.length() > 100) {
			throw new IllegalArgumentException("Tenant name must contain 2 to 100 characters.");
		}
	}

	public String normalizedValue() {
		return value.toLowerCase(Locale.ROOT);
	}

	public boolean conflictsWith(TenantName other) {
		return normalizedValue().equals(other.normalizedValue());
	}
}
