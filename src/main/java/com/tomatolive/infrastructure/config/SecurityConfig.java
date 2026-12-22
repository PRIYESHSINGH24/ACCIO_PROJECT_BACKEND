package com.tomatolive.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.auth.JwtAuthenticationFilter;
import com.tomatolive.common.api.ApiErrorResponse;
import java.time.Clock;
import java.time.Instant;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

  @Bean
  public SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      ObjectMapper objectMapper,
      Clock clock,
      JwtAuthenticationFilter jwtAuthenticationFilter,
      TomatoProperties properties)
      throws Exception {
    return http.csrf(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth -> {
              auth.requestMatchers(
                      "/docs",
                      "/docs/**",
                      "/swagger-ui.html",
                      "/swagger-ui/**",
                      "/v3/api-docs",
                      "/v3/api-docs/**",
                      "/actuator/health",
                      "/actuator/health/**",
                      "/actuator/info")
                  .permitAll()
                  // Payment webhook is authenticated via raw-body HMAC-SHA256 signature.
                  .requestMatchers(HttpMethod.POST, "/api/payments/webhook")
                  .permitAll();
              if (properties.eval().enableActors()) {
                auth.requestMatchers(HttpMethod.POST, "/api/eval/actors").permitAll();
              }
              auth.anyRequest().authenticated();
            })
        .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
        .exceptionHandling(
            exceptions ->
                exceptions
                    .authenticationEntryPoint(
                        (request, response, authException) -> {
                          response.setStatus(HttpStatus.UNAUTHORIZED.value());
                          response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                          ApiErrorResponse body =
                              new ApiErrorResponse(
                                  "UNAUTHORIZED",
                                  "Authentication is required to access this resource",
                                  request.getRequestURI(),
                                  Instant.now(clock));
                          objectMapper.writeValue(response.getOutputStream(), body);
                        })
                    .accessDeniedHandler(
                        (request, response, accessDeniedException) -> {
                          response.setStatus(HttpStatus.FORBIDDEN.value());
                          response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                          ApiErrorResponse body =
                              new ApiErrorResponse(
                                  "FORBIDDEN",
                                  "You do not have permission to perform this action",
                                  request.getRequestURI(),
                                  Instant.now(clock));
                          objectMapper.writeValue(response.getOutputStream(), body);
                        }))
        .build();
  }

  @Bean
  public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }
}
