package com.vengaveci.identity;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

class IdentityTenantApplicationTests {

	@Test
	void applicationClassIsMarkedAsSpringBootApplication() {
		assertTrue(IdentityTenantApplication.class.isAnnotationPresent(SpringBootApplication.class));
	}

}
