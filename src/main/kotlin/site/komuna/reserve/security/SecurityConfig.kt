package site.komuna.reserve.security

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter
import org.springframework.security.web.csrf.CookieCsrfTokenRepository
import org.springframework.security.web.csrf.InvalidCsrfTokenException
import org.springframework.security.web.csrf.MissingCsrfTokenException

import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import site.komuna.reserve.security.token.access.JwtAuthenticationFilter
import site.komuna.reserve.security.web.CsrfCookieFilter

@Configuration
@EnableMethodSecurity
class SecurityConfig(
    private val jwtAuthFilter: JwtAuthenticationFilter
) {

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        return http
            .csrf { csrf ->
                csrf
                    .ignoringRequestMatchers("/auth/**")
                    .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                    .csrfTokenRequestHandler(SpaCsrfTokenRequestHandler())
//                    .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse().apply {
//                        setCookieCustomizer { cookie ->
//                            cookie.secure(true)
//                            cookie.sameSite("Lax")
//                            cookie.path("/")
//                            cookie.domain("vipsound.lmt.technology")
//                        }
//                    })
            }
            .exceptionHandling { exception ->
                exception.accessDeniedHandler { request, response, ex ->
                    when (ex) {

                        is MissingCsrfTokenException -> {
                            response.status = 403
                            response.writer.write(
                                """{"type":"MISSING_ZSRF_TOKEN"}"""
                            )
                        }

                        is InvalidCsrfTokenException -> {
                            response.status = 403
                            response.writer.write(
                                """{"type":"INVALID_ZSRF_TOKEN"}"""
                            )
                        }

                        else -> {
                            response.status = 403
                        }
                    }
                }
            }
            .addFilterAfter(CsrfCookieFilter(), BasicAuthenticationFilter::class.java)
//            .cors {  }
            .cors { it.disable() }
            .httpBasic { it.disable() }
            .formLogin { it.disable() }
            .authorizeHttpRequests {
                it
                    .requestMatchers(
                        "/error",
                        "/swagger-ui.html",
                        "/swagger-ui/**",
                        "/v3/api-docs/**",
                        "/actuator/**",
                        "/api/actuator/**"
                    ).permitAll()
                    .requestMatchers(HttpMethod.GET, "/reservations/**").permitAll()
                    .requestMatchers("/auth/**").permitAll()
                    .requestMatchers("/rooms/**").permitAll()
                    .requestMatchers("/sse").permitAll()
                    .requestMatchers("/users/forgotPassword").permitAll()
                    .requestMatchers("/policy/**").permitAll()
                    .requestMatchers("/google/callback").permitAll()
                    .requestMatchers("/google/**").hasRole("MANAGER")
                    .requestMatchers("/actuator/info", "/actuator/health").permitAll()
                    .requestMatchers("/settings/public").permitAll()
                    .anyRequest().authenticated()
            }
            .addFilterBefore(
                jwtAuthFilter,
                UsernamePasswordAuthenticationFilter::class.java
            )
            .build()
    }

//    @Bean
//    fun corsConfigurationSource(): CorsConfigurationSource {
//        val configuration = CorsConfiguration().apply {
//            allowedOriginPatterns = listOf(
//                "http://localhost:*",
//                "https://localhost:*",
//                "https://vipsound.lmt.technology"
//            )
//            allowedMethods = listOf("*")
//            allowedHeaders = listOf("*")
//            allowCredentials = true
//        }
//
//        val source = UrlBasedCorsConfigurationSource()
//        source.registerCorsConfiguration("/**", configuration)
//        return source
//    }

    @Bean
    fun passwordsEncoder(): PasswordEncoder {
        return BCryptPasswordEncoder()
    }
}