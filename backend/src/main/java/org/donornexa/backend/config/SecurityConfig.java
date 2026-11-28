package org.donornexa.backend.config;

import jakarta.servlet.DispatcherType;
import org.donornexa.backend.security.AccountDetailsService;
import org.donornexa.backend.security.AccountStatusFilter;
import org.donornexa.backend.security.HospitalAccess;
import org.donornexa.backend.security.SecurityErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.savedrequest.NullRequestCache;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain applicationSecurity(HttpSecurity http, AccountDetailsService accounts,
                                            SecurityErrorHandler errors, HospitalAccess hospitals) throws Exception {
        http.authorizeHttpRequests(routes -> routes
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/", "/login", "/register", "/favicon.ico",
                                "/api/csrf", "/api/cities", "/api/public/stats", "/api/public/emergencies").permitAll()
                        .requestMatchers(HttpMethod.GET, "/css/**", "/js/**", "/images/**", "/assets/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/donors", "/api/hospitals/register").permitAll()
                        .requestMatchers("/api/admin/**", "/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/donors/**", "/donor/**").hasRole("DONOR")
                        .requestMatchers("/api/hospitals/**", "/hospital/**").hasRole("HOSPITAL")
                        .requestMatchers(HttpMethod.POST, "/api/requests/{id}/accept", "/api/requests/{id}/decline")
                            .hasRole("DONOR")
                        .requestMatchers(HttpMethod.POST, "/api/requests", "/api/requests/{id}/cancel",
                                "/api/requests/{id}/close")
                            .access((authentication, context) -> new AuthorizationDecision(hospitals.isVerified(authentication.get())))
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.csrfTokenRepository(new HttpSessionCsrfTokenRepository()))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(fixation -> fixation.migrateSession()))
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .formLogin(form -> form.loginProcessingUrl("/api/login").usernameParameter("email")
                        .successHandler((request, response, authentication) -> response.setStatus(204))
                        .failureHandler((request, response, exception) -> errors.respond(
                                request, response, HttpStatus.UNAUTHORIZED, "Invalid email or password"))
                        .permitAll())
                .logout(logout -> logout.logoutUrl("/api/logout").invalidateHttpSession(true)
                        .clearAuthentication(true).deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)).permitAll())
                .httpBasic(AbstractHttpConfigurer::disable)
                .addFilterAfter(new AccountStatusFilter(accounts, errors), SecurityContextHolderFilter.class);
        return http.build();
    }

    // Only the explicit loopback dev profile enables console access. HTTPS never does.
    @Bean
    @Order(1)
    @Profile("dev & !https")
    SecurityFilterChain localH2Console(HttpSecurity http) throws Exception {
        http.securityMatcher("/h2-console/**")
                .authorizeHttpRequests(routes -> routes.anyRequest().permitAll())
                .csrf(AbstractHttpConfigurer::disable)
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()));
        return http.build();
    }
}
