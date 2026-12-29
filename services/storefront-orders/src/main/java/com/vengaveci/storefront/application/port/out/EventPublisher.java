package com.vengaveci.storefront.application.port.out;

/** Publishes one event and returns only after the broker acknowledged it, or throws. */
public interface EventPublisher {

	void publish(String topic, String key, String value);
}
