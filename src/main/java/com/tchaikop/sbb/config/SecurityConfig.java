package com.tchaikop.sbb.config;

import com.tchaikop.sbb.service.CustomOAuth2UserService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
public class SecurityConfig {

    private final CustomOAuth2UserService oauthService;

    public SecurityConfig(CustomOAuth2UserService oauthService) {
        this.oauthService = oauthService;
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.ignoringRequestMatchers("/api/jenny/chat"));

        http.authorizeHttpRequests(auth -> auth
            .requestMatchers(
                "/css/**", "/js/**", "/images/**", "/img/**", "/image/**",
                "/assets/**", "/audio/**", "/favicon.ico",
                "/", "/curriculum", "/roadmap", "/footprint",
                "/api/jenny/chat", "/api/ticker", "/api/startup-radar", "/api/lab-radar",
                "/question/list", "/question/detail/**",
                "/user/login", "/user/signup",
                "/oauth2/**", "/login/oauth2/**"
            ).permitAll()
            .requestMatchers("/admin/**").hasRole("ADMIN")
            .anyRequest().authenticated()
        );

        http.formLogin(form -> form
            .loginPage("/user/login")
            .defaultSuccessUrl("/", true)
        );

        http.oauth2Login(oauth -> oauth
            .loginPage("/user/login")
            .defaultSuccessUrl("/", true)
            .userInfoEndpoint(info -> info.userService(oauthService))
        );

        http.logout(logout -> logout
            .logoutUrl("/user/logout")
            .logoutSuccessUrl("/")
            .invalidateHttpSession(true)
        );

        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration cfg) throws Exception {
        return cfg.getAuthenticationManager();
    }
}
