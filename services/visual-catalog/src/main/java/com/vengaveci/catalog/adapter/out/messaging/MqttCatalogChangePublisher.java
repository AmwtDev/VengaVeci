package com.vengaveci.catalog.adapter.out.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.catalog.application.port.out.CatalogChangePublisher;
import com.vengaveci.catalog.domain.Product;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Publishes product changes to Mosquitto on {@code vengaveci/tenants/{tenantId}/catalog/products/{productId}}, QoS 1
 * and retained, so a POS terminal that connects later still gets each product's latest state. The topic carries the
 * tenant from the product itself, never from the request. A broker that is down does not fail the owner's change.
 */
@Component
public class MqttCatalogChangePublisher implements CatalogChangePublisher, DisposableBean {

	static final String TOPIC = "vengaveci/tenants/%s/catalog/products/%s";
	private static final Logger LOG = LoggerFactory.getLogger(MqttCatalogChangePublisher.class);

	private final boolean enabled;
	private final String brokerUrl;
	private final String username;
	private final String password;
	private final ObjectMapper objectMapper;
	private final MeterRegistry meters;
	private final Clock clock;
	private MqttClient client;

	public MqttCatalogChangePublisher(
			@Value("${catalog.mqtt.enabled:false}") boolean enabled,
			@Value("${catalog.mqtt.broker-url:tcp://localhost:1883}") String brokerUrl,
			@Value("${catalog.mqtt.username:}") String username,
			@Value("${catalog.mqtt.password:}") String password,
			ObjectMapper objectMapper,
			MeterRegistry meters) {
		this.enabled = enabled;
		this.brokerUrl = brokerUrl;
		this.username = username;
		this.password = password;
		this.objectMapper = objectMapper;
		this.meters = meters;
		this.clock = Clock.systemUTC();
	}

	@Override
	public void productChanged(Product product, Change change) {
		if (!enabled) {
			return;
		}
		byte[] payload = payload(product, change);
		String topic = TOPIC.formatted(product.tenantId(), product.id());
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					send(topic, payload);
				}
			});
		} else {
			send(topic, payload);
		}
	}

	private byte[] payload(Product product, Change change) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("messageId", UUID.randomUUID().toString());
		body.put("type", change.name());
		body.put("occurredAt", clock.instant().toString());
		body.put("tenantId", product.tenantId().toString());
		body.put("productId", product.id().toString());
		body.put("name", product.name());
		body.put("unitOfMeasure", product.unitOfMeasure().name());
		body.put("priceCents", product.priceCents());
		body.put("status", product.status().name());
		try {
			return objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
		} catch (Exception exception) {
			throw new IllegalStateException("The catalog change cannot be written.", exception);
		}
	}

	private synchronized void send(String topic, byte[] payload) {
		try {
			MqttMessage message = new MqttMessage(payload);
			message.setQos(1);
			message.setRetained(true);
			connected().publish(topic, message);
			meters.counter("catalog.mqtt.published", "result", "ok").increment();
		} catch (MqttException | RuntimeException exception) {
			meters.counter("catalog.mqtt.published", "result", "error").increment();
			LOG.warn("MQTT publication failed; POS terminals read the change over REST: {}",
					exception.getClass().getName());
		}
	}

	private MqttClient connected() throws MqttException {
		if (client == null) {
			client = new MqttClient(brokerUrl, "visual-catalog-" + UUID.randomUUID(), new MemoryPersistence());
		}
		if (!client.isConnected()) {
			MqttConnectOptions options = new MqttConnectOptions();
			options.setCleanSession(true);
			options.setConnectionTimeout(3);
			options.setAutomaticReconnect(true);
			if (!username.isBlank()) {
				options.setUserName(username);
				options.setPassword(password.toCharArray());
			}
			client.connect(options);
		}
		return client;
	}

	@Override
	public synchronized void destroy() {
		if (client != null) {
			try {
				if (client.isConnected()) {
					client.disconnect(1000);
				}
				client.close();
			} catch (MqttException exception) {
				LOG.debug("MQTT client did not close cleanly.", exception);
			}
		}
	}
}
