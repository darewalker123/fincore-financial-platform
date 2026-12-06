package com.fincore.config;
import io.swagger.v3.oas.models.Components;import io.swagger.v3.oas.models.OpenAPI;import io.swagger.v3.oas.models.security.SecurityScheme;import org.springframework.context.annotation.Bean;import org.springframework.context.annotation.Configuration;
@Configuration public class OpenApiConfig{
 @Bean OpenAPI fincoreApi(){return new OpenAPI().components(new Components().addSecuritySchemes("bearerAuth",new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"))).info(new io.swagger.v3.oas.models.info.Info().title("FinCore API").version("v1").description("Financial transaction and reconciliation API. Protected routes require a Bearer JWT."));}
}
