package com.vengaveci.stores;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

class StoreConfigApplicationTests {

	@Test
	void applicationClassIsMarkedAsSpringBootApplication() {
		assertTrue(StoreConfigApplication.class.isAnnotationPresent(SpringBootApplication.class));
	}

}
