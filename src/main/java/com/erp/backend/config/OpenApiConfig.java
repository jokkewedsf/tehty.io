package com.erp.backend.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The OpenAPI description at /api/v1/openapi.json, used to generate typed clients (web, mobile). */
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI kenttaApi() {
        return new OpenAPI()
            .info(new Info().title("Kenttä API").version("v1")
                .description("REST API of Kenttä. Authenticate with POST /api/v1/auth/login and send the token as a Bearer token."))
            .components(new Components().addSecuritySchemes("bearer",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }

    /** Handlers are mapped under /api; clients should call the versioned /api/v1 form (see ApiVersionFilter). */
    @Bean
    OpenApiCustomizer versionedPaths() {
        return api -> {
            Paths versioned = new Paths();
            api.getPaths().forEach((path, item) -> versioned.addPathItem(path.replaceFirst("^/api/", "/api/v1/"), item));
            api.setPaths(versioned);
        };
    }
}
