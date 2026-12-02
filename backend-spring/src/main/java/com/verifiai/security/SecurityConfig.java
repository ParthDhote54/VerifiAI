package com.verifiai.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.verifiai.common.ApiErrors;
import com.verifiai.common.ApiException;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration
public class SecurityConfig {
    private final ObjectMapper mapper;
    private final Set<String> origins;
    private final boolean readOnly;
    private final boolean localBasic;
    private final int concurrency;

    public SecurityConfig(ObjectMapper mapper, @Value("${verifiai.allowed-origins}") String origins,
                          @Value("${verifiai.read-only}") boolean readOnly, @Value("${verifiai.local-basic:true}") boolean localBasic,
                          @Value("${verifiai.hosted:false}") boolean hosted, @Value("${server.servlet.session.cookie.secure:false}") boolean secure,
                          @Value("${verifiai.operation-concurrency}") int concurrency) {
        if (concurrency < 1 || concurrency > 32) throw new IllegalArgumentException("Operation concurrency must be between 1 and 32");
        this.origins = Arrays.stream(origins.split(",")).map(String::strip).filter(value -> !value.isEmpty()).collect(Collectors.toUnmodifiableSet());
        if (hosted && (!secure || localBasic || !readOnly || this.origins.isEmpty() || this.origins.stream().anyMatch(value -> !value.startsWith("https://")))) {
            throw new IllegalArgumentException("Hosted demo requires HTTPS origins, secure cookies, read-only mode and disabled local Basic authentication");
        }
        this.mapper = mapper;
        this.readOnly = readOnly;
        this.localBasic = localBasic;
        this.concurrency = concurrency;
    }

    @Bean static BCryptPasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }
    @Bean HttpSessionSecurityContextRepository sessionContexts() { return new HttpSessionSecurityContextRepository(); }
    @Bean HttpSessionCsrfTokenRepository sessionCsrf() { return new HttpSessionCsrfTokenRepository(); }

    @Bean
    AuthenticationManager sessionAuthentication(Accounts accounts, BCryptPasswordEncoder encoder) {
        return authentication(accounts, encoder, false);
    }

    private AuthenticationManager authentication(Accounts accounts, BCryptPasswordEncoder encoder, boolean operatorOnly) {
        var provider = new DaoAuthenticationProvider(name -> accounts.details(name, operatorOnly));
        provider.setPasswordEncoder(encoder);
        return new ProviderManager(provider);
    }

    @Bean @Order(1)
    SecurityFilterChain localTooling(HttpSecurity http, Accounts accounts, BCryptPasswordEncoder encoder) throws Exception {
        http.securityMatcher(request -> {
            String authorization = request.getHeader("Authorization");
            return localBasic && authorization != null && authorization.toLowerCase(Locale.ROOT).startsWith("basic ");
        }).authenticationManager(authentication(accounts, encoder, true))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable()).logout(logout -> logout.disable())
                .httpBasic(basic -> basic.authenticationEntryPoint(unauthorized(true)))
                .addFilterAfter(new ApiWriteGuard(mapper, origins, readOnly, concurrency), BasicAuthenticationFilter.class);
        return authorize(http, true).build();
    }

    @Bean @Order(2)
    SecurityFilterChain browser(HttpSecurity http, HttpSessionSecurityContextRepository contexts, HttpSessionCsrfTokenRepository csrf) throws Exception {
        http.securityContext(context -> context.securityContextRepository(contexts).requireExplicitSave(true))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .csrf(config -> config.csrfTokenRepository(csrf))
                .requestCache(cache -> cache.disable())
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                            throws IOException, ServletException {
                        var session = request.getSession(false);
                        if (session != null && session.getAttribute(AuthApi.EXPIRES) instanceof Instant expiry && !Instant.now().isBefore(expiry)) {
                            session.invalidate();
                        }
                        chain.doFilter(request, response);
                    }
                }, SecurityContextHolderFilter.class)
                .addFilterAfter(new ApiWriteGuard(mapper, origins, readOnly, concurrency), CsrfFilter.class)
                .logout(logout -> logout.logoutUrl("/api/v1/auth/logout").deleteCookies("VERIFIAI_SESSION")
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)));
        return authorize(http, false).build();
    }

    private HttpSecurity authorize(HttpSecurity http, boolean basic) throws Exception {
        return http.headers(headers -> headers.referrerPolicy(policy -> policy.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .permissionsPolicyHeader(policy -> policy.policy("camera=(), microphone=(), geolocation=()")))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized(basic))
                        .accessDeniedHandler((request, response, error) -> {
                            response.setStatus(403);
                            response.setContentType("application/json");
                            mapper.writeValue(response.getOutputStream(), ApiErrors.body("FORBIDDEN", "Access denied or expired form token"));
                        }))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/actuator/health/**", "/api/v1/about").permitAll();
                    var swagger = auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html");
                    if (localBasic) swagger.permitAll();
                    else swagger.hasRole("ADMIN");
                    if (basic) auth.requestMatchers("/api/v1/auth/**").denyAll();
                    else auth.requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf").permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                            .requestMatchers(HttpMethod.GET, "/api/v1/auth/me").authenticated();
                    auth.requestMatchers("/actuator/metrics/**").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.POST, "/api/v1/jobs/import", "/api/v1/evaluations/**").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.GET, "/api/v1/evaluations/**", "/api/v1/jobs").authenticated()
                            .requestMatchers("/api/v1/**").hasRole("CANDIDATE")
                            .anyRequest().denyAll();
                });
    }

    private AuthenticationEntryPoint unauthorized(boolean basic) {
        return (request, response, error) -> {
            response.setContentType("application/json");
            if (error instanceof InternalAuthenticationServiceException) {
                var unavailable = ApiException.databaseUnavailable();
                response.setStatus(unavailable.status().value());
                mapper.writeValue(response.getOutputStream(), ApiErrors.body(unavailable.code(), unavailable.getMessage()));
            } else {
                response.setStatus(401);
                if (basic) response.setHeader("WWW-Authenticate", "Basic realm=\"VerifiAI local operator\"");
                mapper.writeValue(response.getOutputStream(), ApiErrors.body("UNAUTHENTICATED", "Authentication required"));
            }
        };
    }

    @Bean
    OpenAPI apiDocumentation() {
        return new OpenAPI().info(new io.swagger.v3.oas.models.info.Info().title("VerifiAI Business API").version("v1"))
                .components(new Components().addSecuritySchemes("session", new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.COOKIE).name("VERIFIAI_SESSION")))
                .addSecurityItem(new SecurityRequirement().addList("session"));
    }
}
