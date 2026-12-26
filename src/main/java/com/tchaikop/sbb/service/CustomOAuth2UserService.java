package com.tchaikop.sbb.service;

import com.tchaikop.sbb.entity.SiteUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@SuppressWarnings({"rawtypes", "unchecked"})
public class CustomOAuth2UserService extends DefaultOAuth2UserService {

    private final TelegramNotifier telegramNotifier;

    public CustomOAuth2UserService(TelegramNotifier telegramNotifier) {
        this.telegramNotifier = telegramNotifier;
    }

    @PersistenceContext
    private EntityManager em;

    @Override
    @Transactional
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2User oauth2User = super.loadUser(userRequest);

        Object rawEmail = oauth2User.getAttributes().get("email");
        String email = rawEmail == null ? "" : String.valueOf(rawEmail).trim().toLowerCase();
        if (email.isEmpty()) {
            throw new OAuth2AuthenticationException("Google email not found");
        }

        List found = em.createQuery("SELECT u FROM SiteUser u WHERE LOWER(u.email) = :email")
            .setParameter("email", email)
            .setMaxResults(1)
            .getResultList();

        SiteUser user;
        if (!found.isEmpty()) {
            user = (SiteUser) found.get(0);
        } else {
            user = new SiteUser();
            user.setEmail(email);
            user.setUsername(buildUniqueUsername(email));
            user.setPassword("{oauth2}" + UUID.randomUUID());
            em.persist(user);
            telegramNotifier.notifyNewUser(user.getUsername(), "Google 로그인 가입");
        }

        String adminEmail = System.getenv("ADMIN_EMAIL");
        boolean isAdmin = adminEmail != null
            && !adminEmail.isBlank()
            && adminEmail.trim().equalsIgnoreCase(email);
        String role = isAdmin ? "ROLE_ADMIN" : "ROLE_USER";

        Map attrs = new HashMap(oauth2User.getAttributes());
        attrs.put("username", user.getUsername());

        return new DefaultOAuth2User(
            Collections.singletonList(new SimpleGrantedAuthority(role)),
            attrs,
            "username"
        );
    }

    private String buildUniqueUsername(String email) {
        int atIdx = email.indexOf('@');
        String base = atIdx > 0 ? email.substring(0, atIdx) : email;
        base = base.replaceAll("[^a-zA-Z0-9._-]", "");
        if (base.isEmpty()) base = "google_user";

        String candidate = base;
        int seq = 1;
        while (existsUsername(candidate)) {
            candidate = base + "_g" + seq;
            seq++;
        }
        return candidate;
    }

    private boolean existsUsername(String username) {
        List rows = em.createQuery("SELECT u.id FROM SiteUser u WHERE u.username = :username")
            .setParameter("username", username)
            .setMaxResults(1)
            .getResultList();
        return !rows.isEmpty();
    }
}
