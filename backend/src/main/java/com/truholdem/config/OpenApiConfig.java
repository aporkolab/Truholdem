package com.truholdem.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The API documentation at {@code /api/swagger-ui.html}. The server address comes from the request.
 */
@Configuration
public class OpenApiConfig {

    private static final String REPOSITORY = "https://github.com/aporkolab/Truholdem";

    /** Controllers refer to it with {@code @SecurityRequirement(name = "bearerAuth")}. */
    private static final String SECURITY_SCHEME = "bearerAuth";

    @Bean
    public OpenAPI truholdemOpenAPI(@Value("${app.version}") String version) {
        return new OpenAPI()
                .info(new Info()
                        .title("TruHoldem API")
                        .version(version)
                        .description("""
                                Texas Hold'em games against people and bots, tournaments, hand analysis and statistics.

                                Games are open to guests. The protected endpoints need an access token from \
                                `POST /auth/login` in the `Authorization: Bearer …` header; \
                                `POST /auth/refresh` renews it. Every error has the body described by `ErrorResponse`.
                                """)
                        .contact(new Contact().name("TruHoldem on GitHub").url(REPOSITORY))
                        .license(new License().name("MIT License").url("https://opensource.org/licenses/MIT")))
                .components(new Components().addSecuritySchemes(SECURITY_SCHEME, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")));
    }

    @Bean
    public GroupedOpenApi gameApi() {
        return group("1-game", "Game", "/v1/poker/**");
    }

    @Bean
    public GroupedOpenApi tournamentApi() {
        return group("2-tournament", "Tournaments", "/v1/tournaments/**");
    }

    @Bean
    public GroupedOpenApi analysisApi() {
        return group("3-analysis", "Hand analysis", "/v1/analysis/**");
    }

    @Bean
    public GroupedOpenApi authApi() {
        return group("4-auth", "Login and users", "/auth/**", "/v1/users/**");
    }

    @Bean
    public GroupedOpenApi statisticsApi() {
        return group("5-statistics", "Statistics, achievements and hand history",
                "/stats/**", "/v1/achievements/**", "/v1/history/**");
    }

    private static GroupedOpenApi group(String name, String displayName, String... paths) {
        return GroupedOpenApi.builder()
                .group(name)
                .displayName(displayName)
                .pathsToMatch(paths)
                .build();
    }
}
