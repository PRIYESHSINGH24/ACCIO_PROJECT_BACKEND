package com.tomatolive.infrastructure.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

  public static final String BEARER_AUTH_SCHEME = "bearerAuth";

  @Bean
  public OpenAPI tomatoLiveOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("Tomato Live API")
                .version("0.1.0")
                .description(
                    "Order dispatch, signed payment webhooks, Redis GEO rider tracking, "
                        + "SSE live tracking, and grounded AI support backend."))
        .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH_SCHEME))
        .components(
            new Components()
                .addSecuritySchemes(
                    BEARER_AUTH_SCHEME,
                    new SecurityScheme()
                        .name(BEARER_AUTH_SCHEME)
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")));
  }
}
