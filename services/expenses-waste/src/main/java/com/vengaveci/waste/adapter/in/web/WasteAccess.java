package com.vengaveci.waste.adapter.in.web;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import com.vengaveci.waste.application.policy.WasteAccessPolicy;
import com.vengaveci.waste.domain.WasteOperation;

/** Passes the roles of the verified token to {@link WasteAccessPolicy}. */
@Component("wasteAccess")
public class WasteAccess {

	private static final String ROLE_PREFIX = "ROLE_";

	public boolean permits(Authentication authentication, WasteOperation operation) {
		List<String> roles = authentication.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.filter(authority -> authority != null && authority.startsWith(ROLE_PREFIX))
				.map(authority -> authority.substring(ROLE_PREFIX.length()))
				.toList();
		return WasteAccessPolicy.permits(roles, operation);
	}
}
