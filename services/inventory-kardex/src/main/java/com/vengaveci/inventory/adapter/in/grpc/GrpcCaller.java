package com.vengaveci.inventory.adapter.in.grpc;

import java.util.UUID;

import io.grpc.Context;

/** The tenant of a verified gRPC call, set by {@link GrpcAuthInterceptor}. */
final class GrpcCaller {

	static final Context.Key<UUID> TENANT = Context.key("vengaveci-tenant-id");

	private GrpcCaller() {
	}
}
