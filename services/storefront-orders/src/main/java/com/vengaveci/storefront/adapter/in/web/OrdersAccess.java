package com.vengaveci.storefront.adapter.in.web;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import com.vengaveci.storefront.application.policy.OrdersAccessPolicy;
import com.vengaveci.storefront.application.usecase.OrderQueryUseCase.Viewer;
import com.vengaveci.storefront.domain.OrdersOperation;

/** Passes the roles of the verified token to {@link OrdersAccessPolicy}, and tells customers from store staff. */
@Component("ordersAccess")
public class OrdersAccess {

	private static final String ROLE_PREFIX = "ROLE_";

	private final CallerTenantResolver callerTenant;

	public OrdersAccess(CallerTenantResolver callerTenant) {
		this.callerTenant = callerTenant;
	}

	public boolean permits(Authentication authentication, OrdersOperation operation) {
		return OrdersAccessPolicy.permits(roles(authentication), operation);
	}

	/** Staff see their tenant's orders (tenant from the token); a customer sees their own (the token's subject). */
	Viewer viewer(Authentication authentication, Jwt jwt) {
		if (OrdersAccessPolicy.isStaff(roles(authentication))) {
			return new Viewer.Staff(callerTenant.resolve(jwt));
		}
		return new Viewer.Customer(jwt.getSubject());
	}

	private static List<String> roles(Authentication authentication) {
		return authentication.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.filter(authority -> authority != null && authority.startsWith(ROLE_PREFIX))
				.map(authority -> authority.substring(ROLE_PREFIX.length()))
				.toList();
	}
}
