package com.vengaveci.promotions.adapter.in.web;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import com.vengaveci.promotions.application.policy.PromotionsAccessPolicy;
import com.vengaveci.promotions.domain.PromotionsOperation;

/** Passes the roles of the verified token to {@link PromotionsAccessPolicy}. */
@Component("promotionsAccess")
public class PromotionsAccess {

	private static final String ROLE_PREFIX = "ROLE_";

	public boolean permits(Authentication authentication, PromotionsOperation operation) {
		List<String> roles = authentication.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.filter(authority -> authority != null && authority.startsWith(ROLE_PREFIX))
				.map(authority -> authority.substring(ROLE_PREFIX.length()))
				.toList();
		return PromotionsAccessPolicy.permits(roles, operation);
	}
}
