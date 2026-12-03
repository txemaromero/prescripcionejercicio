package es.prescripcionejercicio.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.Rol;
import es.prescripcionejercicio.entity.Usuario;
import es.prescripcionejercicio.repository.UsuarioRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Mejora 13.3: usuarios persistentes en base de datos y su administración. */
class UsuariosTest extends PruebaWebBase {

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private Usuario usuario(String nombre) {
        return usuarioRepository.findByUsername(nombre).orElseThrow();
    }

    @Test
    void alArrancar_existenLosCuatroUsuariosConContrasenaCifrada() {
        assertThat(usuarioRepository.findAllByOrderByUsernameAsc())
                .extracting(Usuario::getUsername, Usuario::getRol, Usuario::isActivo)
                .contains(tuple("admin", Rol.ADMIN, true), tuple("fisio1", Rol.FISIO1, true),
                        tuple("fisio2", Rol.FISIO2, true), tuple("medico", Rol.MEDICO, true));
        Usuario medico = usuario("medico");
        assertThat(medico.getPassword()).startsWith("$2a$").isNotEqualTo("medico");
        assertThat(passwordEncoder.matches("medico", medico.getPassword())).isTrue();
    }

    @Test
    void usuarioDesactivado_noPuedeIniciarSesion() throws Exception {
        Usuario fisio2 = usuario("fisio2");
        mockMvc.perform(post("/admin/usuarios/{id}/activo", fisio2.getId()).with(csrf()).param("activo", "false")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(flash().attribute("mensaje", containsString("desactivado")));
        try {
            mockMvc.perform(formLogin("/login").user("fisio2").password("fisio2"))
                    .andExpect(unauthenticated());
        } finally {
            fisio2.setActivo(true);
            usuarioRepository.save(fisio2);
        }
        mockMvc.perform(formLogin("/login").user("fisio2").password("fisio2"))
                .andExpect(authenticated().withUsername("fisio2"));
    }

    @Test
    void cambioDeContrasena_permiteEntrarConLaNueva() throws Exception {
        Usuario fisio1 = usuario("fisio1");
        String original = fisio1.getPassword();
        try {
            mockMvc.perform(post("/admin/usuarios/{id}/clave", fisio1.getId()).with(csrf()).param("clave", "NuevaClave2026")
                            .with(user("admin").roles("ADMIN")))
                    .andExpect(flash().attribute("mensaje", containsString("actualizada")));
            mockMvc.perform(formLogin("/login").user("fisio1").password("NuevaClave2026"))
                    .andExpect(authenticated().withUsername("fisio1"));
            mockMvc.perform(formLogin("/login").user("fisio1").password("fisio1"))
                    .andExpect(unauthenticated());
        } finally {
            Usuario restaurado = usuario("fisio1");
            restaurado.setPassword(original);
            usuarioRepository.save(restaurado);
        }
    }

    @Test
    void contrasenaDemasiadoCorta_seRechaza() throws Exception {
        mockMvc.perform(post("/admin/usuarios/{id}/clave", usuario("medico").getId()).with(csrf()).param("clave", "corta")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(flash().attribute("error", containsString("al menos 8 caracteres")));
        assertThat(passwordEncoder.matches("medico", usuario("medico").getPassword())).isTrue();
    }

    @Test
    void elAdminNoPuedeDesactivarseASiMismo() throws Exception {
        mockMvc.perform(post("/admin/usuarios/{id}/activo", usuario("admin").getId()).with(csrf()).param("activo", "false")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(flash().attribute("error", containsString("tu propio usuario")));
        assertThat(usuario("admin").isActivo()).isTrue();
    }

    @Test
    void paginaDeUsuarios_soloParaAdmin() throws Exception {
        mockMvc.perform(get("/admin/usuarios").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(containsString("medico"), containsString("fisio2"),
                        containsString("Cambiar contraseña"))));
        mockMvc.perform(get("/admin/usuarios").with(user("medico").roles("MEDICO")))
                .andExpect(status().isForbidden());
    }
}
