package com.vengaveci.assistant.adapter.out.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.Fixtures;
import com.vengaveci.assistant.application.exception.InvalidEventException;
import com.vengaveci.assistant.domain.RiskSignal;

class RiskSignalCodecTests {

	private final RiskSignalCodec codec = new RiskSignalCodec(new ObjectMapper());

	@Test
	void aJobReadsBackAsTheSameSignal() {
		RiskSignal signal = Fixtures.signal();
		assertEquals(signal, codec.decode(codec.encode(signal)));
	}

	@Test
	void anUnreadableJobIsInvalid() {
		assertThrows(InvalidEventException.class, () -> codec.decode("not a job".getBytes(StandardCharsets.UTF_8)));
		assertThrows(InvalidEventException.class, () -> codec.decode("{\"eventId\":\"x\"}".getBytes(StandardCharsets.UTF_8)));
	}
}
