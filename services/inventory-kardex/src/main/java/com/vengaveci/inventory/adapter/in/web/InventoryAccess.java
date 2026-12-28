package com.vengaveci.inventory.adapter.in.web;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import com.vengaveci.inventory.application.policy.InventoryAccessPolicy;
import com.vengaveci.inventory.domain.InventoryOperation;

/** Passes the roles of the verified token to {@link InventoryAccessPolicy}. */
@Component("inventoryAccess")
public class InventoryAccess {

	private static final String ROLE_PREFIX = "ROLE_";

	public boolean permits(Authentication authentication, InventoryOperation operation) {
		List<String> roles = authentication.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.filter(authority -> authority != null && authority.startsWith(ROLE_PREFIX))
				.map(authority -> authority.substring(ROLE_PREFIX.length()))
				.toList();
		return InventoryAccessPolicy.permits(roles, operation);
	}
}
