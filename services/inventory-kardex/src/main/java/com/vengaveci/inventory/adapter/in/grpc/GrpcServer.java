package com.vengaveci.inventory.adapter.in.grpc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Component;

import com.vengaveci.inventory.application.usecase.StockQueryUseCase;

import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;

/** Runs the gRPC server next to the HTTP server, on inventory.grpc.port (9084 by default). */
@Component
public class GrpcServer implements SmartLifecycle {

	private final int configuredPort;
	private final StockQueryUseCase stockQuery;
	private final JwtDecoder jwtDecoder;
	private volatile Server server;

	GrpcServer(
			@Value("${inventory.grpc.port:9084}") int configuredPort,
			StockQueryUseCase stockQuery,
			@Qualifier("inventoryJwtDecoder") JwtDecoder jwtDecoder) {
		this.configuredPort = configuredPort;
		this.stockQuery = stockQuery;
		this.jwtDecoder = jwtDecoder;
	}

	@Override
	public void start() {
		try {
			server = NettyServerBuilder.forPort(configuredPort)
					.addService(ServerInterceptors.intercept(
							new StockAvailabilityGrpcService(stockQuery),
							new GrpcAuthInterceptor(jwtDecoder)))
					.build()
					.start();
		} catch (IOException exception) {
			throw new UncheckedIOException("The gRPC server could not start on port " + configuredPort + ".",
					exception);
		}
	}

	@Override
	public void stop() {
		Server running = server;
		if (running != null) {
			running.shutdown();
			try {
				running.awaitTermination(5, TimeUnit.SECONDS);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
			}
			running.shutdownNow();
			server = null;
		}
	}

	@Override
	public boolean isRunning() {
		return server != null && !server.isShutdown();
	}

	/** The bound port; differs from the configured one when that is 0 (tests). */
	public int port() {
		return server.getPort();
	}
}
