package es.prescripcionejercicio.config;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationEventPublisher;
import org.springframework.security.authorization.SpringAuthorizationEventPublisher;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import es.prescripcionejercicio.service.AuditoriaService;
import es.prescripcionejercicio.service.LimitePeticionesService;
import es.prescripcionejercicio.service.ProteccionLoginService;

/**
 * Autenticación según app.seguridad.modo: bd (usuarios de la base de datos, UsuarioService) u oidc (Keycloak,
 * OidcConfig); autorización por rol y prefijo igual en los dos.
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(KeycloakProperties.class)
public class SecurityConfig {

    public static final String MODO_OIDC = "oidc";

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    /** Roles que pueden usar cada prefijo de área. */
    private static final Map<String, Set<String>> ROLES_POR_PREFIJO = new LinkedHashMap<>();
    /** Roles que pueden completar cada tipo de formulario (último segmento del POST). */
    private static final Map<String, Set<String>> ROLES_POR_ACCION = new LinkedHashMap<>();

    static {
        ROLES_POR_PREFIJO.put("medico", Set.of("MEDICO", "ADMIN"));
        ROLES_POR_PREFIJO.put("fisio1", Set.of("FISIO1", "ADMIN"));
        ROLES_POR_PREFIJO.put("fisio2", Set.of("FISIO2", "ADMIN"));
        ROLES_POR_PREFIJO.put("admin", Set.of("ADMIN"));

        ROLES_POR_ACCION.put("evaluacion-medica", Set.of("MEDICO", "ADMIN"));
        ROLES_POR_ACCION.put("seguimiento-medico", Set.of("MEDICO", "ADMIN"));
        ROLES_POR_ACCION.put("evaluacion-fisica", Set.of("FISIO1", "ADMIN"));
        ROLES_POR_ACCION.put("prescripcion", Set.of("FISIO1", "ADMIN"));
        ROLES_POR_ACCION.put("seguimiento-fisio", Set.of("FISIO1", "ADMIN"));
        ROLES_POR_ACCION.put("reprogramar-cita", Set.of("FISIO1", "ADMIN"));
        ROLES_POR_ACCION.put("no-acudio", Set.of("FISIO1", "ADMIN"));
        ROLES_POR_ACCION.put("entrenamiento", Set.of("FISIO2", "ADMIN"));
        ROLES_POR_ACCION.put("subir-entrenamiento", Set.of("FISIO2", "ADMIN"));
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** Publica los accesos denegados como eventos de aplicación (los registra la auditoría). */
    @Bean
    public AuthorizationEventPublisher authorizationEventPublisher(ApplicationEventPublisher publisher) {
        return new SpringAuthorizationEventPublisher(publisher);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ProteccionLoginService proteccionLogin,
            LimitePeticionesService limitePeticiones, AuditoriaService auditoria,
            @Value("${app.seguridad.modo:bd}") String modo, @Value("${app.metricas.token:}") String tokenMetricas,
            ObjectProvider<GrantedAuthoritiesMapper> rolesDeKeycloak,
            ObjectProvider<CierreSesionKeycloak> cierreSesionKeycloak) throws Exception {
        // CSRF activo (por defecto): los formularios con th:action incluyen el token _csrf automáticamente
        http
            // Límite por IP en las rutas públicas con token (en los dos modos)
            .addFilterBefore(new FiltroLimitePeticiones(limitePeticiones), UsernamePasswordAuthenticationFilter.class)
            // Mejora 17: métricas para Prometheus solo con su token (sin sesión ni login)
            .addFilterBefore(new FiltroTokenMetricas(tokenMetricas), UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> {
                auth.requestMatchers("/login", "/css/**", "/js/**", "/respuesta/**",
                        "/entrenamiento/resumen/**", "/error").permitAll();
                // Salud para Docker y la monitorización (el detalle por componente solo lo ve ADMIN)
                auth.requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info")
                        .permitAll();
                auth.requestMatchers(HttpMethod.GET, FiltroTokenMetricas.RUTA).permitAll();
                // Mejora 12: imágenes del catálogo, que muestra el resumen público del paciente
                auth.requestMatchers(HttpMethod.GET, "/catalogo/ejercicios/*/imagen").permitAll();
                // POST de cada formulario: debe cumplirse el rol del prefijo y el del tipo de tarea
                ROLES_POR_PREFIJO.forEach((prefijo, rolesPrefijo) ->
                        ROLES_POR_ACCION.forEach((accion, rolesAccion) -> {
                            String[] permitidos = rolesPrefijo.stream()
                                    .filter(rolesAccion::contains).sorted().toArray(String[]::new);
                            String ruta = "/" + prefijo + "/tasks/*/" + accion;
                            if (permitidos.length == 0) {
                                auth.requestMatchers(HttpMethod.POST, ruta).denyAll();
                            } else {
                                auth.requestMatchers(HttpMethod.POST, ruta).hasAnyRole(permitidos);
                            }
                        }));
                auth.requestMatchers("/medico", "/start", "/medico/**").hasAnyRole("MEDICO", "ADMIN");
                auth.requestMatchers("/fisio1", "/fisio1/**").hasAnyRole("FISIO1", "ADMIN");
                auth.requestMatchers("/fisio2", "/fisio2/**").hasAnyRole("FISIO2", "ADMIN");
                auth.requestMatchers("/admin", "/admin/**").hasRole("ADMIN");
                auth.anyRequest().authenticated();
            })
            // HSTS solo en un dominio real servido por HTTPS (detrás del proxy): en localhost obligaría al navegador
            // a usar HTTPS también en http://localhost:9090 (ejecución con Maven)
            .headers(cabeceras -> cabeceras.httpStrictTransportSecurity(hsts -> hsts
                .requestMatcher(peticion -> peticion.isSecure()
                        && !"localhost".equalsIgnoreCase(peticion.getServerName()))));
        if (MODO_OIDC.equals(modo)) {
            // Login con Keycloak: sin sesión se va directamente a su página; los roles salen del token y al cerrar
            // la sesión también se cierra la de Keycloak (los intentos fallidos los limita Keycloak)
            http
                .oauth2Login(oidc -> oidc
                    .loginPage("/login")
                    .defaultSuccessUrl("/", true)
                    .failureHandler((peticion, respuesta, error) -> {
                        log.warn("Inicio de sesión con Keycloak fallido: {}", error.getMessage());
                        respuesta.sendRedirect(peticion.getContextPath() + "/login?error");
                    })
                    .userInfoEndpoint(usuario -> usuario.userAuthoritiesMapper(rolesDeKeycloak.getObject())))
                .exceptionHandling(errores -> errores.authenticationEntryPoint(
                    new LoginUrlAuthenticationEntryPoint("/oauth2/authorization/" + OidcConfig.REGISTRO)))
                .logout(logout -> logout
                    .logoutUrl("/logout")
                    .addLogoutHandler(cierreSesionKeycloak.getObject())
                    .invalidateHttpSession(true)
                    .deleteCookies("JSESSIONID")
                    .logoutSuccessUrl("/login?logout"));
        } else {
            // Usuarios de PostgreSQL con formulario propio y bloqueo por intentos fallidos
            http
                .addFilterBefore(new FiltroBloqueoLogin(proteccionLogin, auditoria),
                    UsernamePasswordAuthenticationFilter.class)
                .formLogin(form -> form
                    .loginPage("/login")
                    .defaultSuccessUrl("/", true)
                    .permitAll())
                .logout(logout -> logout
                    .logoutUrl("/logout")
                    .invalidateHttpSession(true)
                    .deleteCookies("JSESSIONID")
                    .logoutSuccessUrl("/login?logout"));
        }
        return http.build();
    }
}
