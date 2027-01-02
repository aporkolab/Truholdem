package com.truholdem.config;

import com.truholdem.security.OAuth2AuthenticationSuccessHandler;
import com.truholdem.security.SecurityErrorHandler;
import com.truholdem.security.UserTokenConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;

/**
 * Who may call what. Requests carry an access token in the {@code Authorization} header; there is
 * no session and no cookie, so there is nothing for a CSRF attack to use either.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final Logger logger = LoggerFactory.getLogger(SecurityConfig.class);

    /** Somebody who calls these has no valid access token yet or not any more. */
    private static final RequestMatcher LOGIN_ENDPOINTS = new OrRequestMatcher(
            PathPatternRequestMatcher.pathPattern("/auth/login"),
            PathPatternRequestMatcher.pathPattern("/auth/register"),
            PathPatternRequestMatcher.pathPattern("/auth/refresh"),
            PathPatternRequestMatcher.pathPattern("/auth/oauth2/**"));

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   AppProperties properties,
                                                   CorsConfigurationSource corsConfigurationSource,
                                                   UserTokenConverter userTokenConverter,
                                                   SecurityErrorHandler errorHandler,
                                                   OAuth2Config oAuth2Config,
                                                   OAuth2AuthenticationSuccessHandler oAuth2SuccessHandler) {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler))
                .oauth2ResourceServer(server -> server
                        .bearerTokenResolver(bearerTokenResolver())
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(userTokenConverter)))
                .authorizeHttpRequests(requests -> {
                    if (properties.security().prometheusPublic()) {
                        requests.requestMatchers("/actuator/prometheus").permitAll();
                    }
                    requests
                            .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                            .requestMatchers(LOGIN_ENDPOINTS).permitAll()
                            .requestMatchers("/").permitAll()
                            .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()
                            .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                            .requestMatchers("/actuator/**").hasRole("ADMIN")
                            // The handshake is open, WebSocketAuthInterceptor checks the STOMP session
                            .requestMatchers("/ws/**").permitAll()
                            // Guests may play; GameAuthorizationService decides who controls which seat
                            .requestMatchers("/v1/poker/game/**").permitAll()
                            .requestMatchers(HttpMethod.GET, "/stats/**").permitAll()
                            .anyRequest().authenticated();
                });

        if (oAuth2Config.isAnyOAuthConfigured()) {
            http.oauth2Login(login -> login
                    .authorizationEndpoint(endpoint -> endpoint.baseUri("/auth/oauth2/authorize"))
                    .redirectionEndpoint(endpoint -> endpoint.baseUri("/auth/oauth2/callback/*"))
                    .successHandler(oAuth2SuccessHandler)
                    .failureHandler((request, response, exception) -> {
                        logger.warn("OAuth2 login failed: {}", exception.getMessage());
                        response.sendRedirect(properties.frontendUrl() + "/auth/login?error=oauth_failed");
                    }));
        }
        return http.build();
    }

    /**
     * Ignores the token where it is not needed: the web client sends its expired one along with the
     * refresh request, which would otherwise be refused.
     */
    private static BearerTokenResolver bearerTokenResolver() {
        DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
        return request -> LOGIN_ENDPOINTS.matches(request) ? null : delegate.resolve(request);
    }

    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService userDetailsService,
                                                       PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(AppProperties properties) {
        AppProperties.Cors cors = properties.cors();
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(cors.allowedOrigins());
        configuration.setAllowedMethods(cors.allowedMethods());
        configuration.setAllowedHeaders(cors.allowedHeaders());
        configuration.setAllowCredentials(cors.allowCredentials());
        configuration.setMaxAge(Duration.ofHours(1));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
