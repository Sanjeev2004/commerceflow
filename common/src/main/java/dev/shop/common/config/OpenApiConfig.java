package dev.shop.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;

@Configuration
public class OpenApiConfig {
    @Bean OpenAPI openAPI(@Value("${spring.application.name:commerce}") String service) {
        return new OpenAPI()
                .info(new Info().title("CommerceFlow " + service).version("1.0.0")
                        .description("HTTP API for this CommerceFlow service. Obtain a token with POST /api/auth/login and send it as Authorization: Bearer. Interactive docs are served by each service at /swagger-ui/index.html."))
                .components(new Components().addSecuritySchemes("bearer", new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }
}
