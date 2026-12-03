package es.prescripcionejercicio.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.entity.Rol;
import es.prescripcionejercicio.entity.Usuario;
import es.prescripcionejercicio.repository.UsuarioRepository;

/**
 * Crea los cuatro usuarios del proceso si la tabla está vacía. Sus nombres deben coincidir con los
 * propietarios potenciales del BPMN; las contraseñas iniciales salen de USER_*_PASSWORD.
 */
@Component
@Order(0)
public class UsuariosIniciales implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(UsuariosIniciales.class);

    private final UsuarioRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final String claveMedico;
    private final String claveFisio1;
    private final String claveFisio2;
    private final String claveAdmin;

    public UsuariosIniciales(UsuarioRepository repository, PasswordEncoder passwordEncoder,
                             @Value("${app.usuarios.medico-password:medico}") String claveMedico,
                             @Value("${app.usuarios.fisio1-password:fisio1}") String claveFisio1,
                             @Value("${app.usuarios.fisio2-password:fisio2}") String claveFisio2,
                             @Value("${app.usuarios.admin-password:admin}") String claveAdmin) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.claveMedico = claveMedico;
        this.claveFisio1 = claveFisio1;
        this.claveFisio2 = claveFisio2;
        this.claveAdmin = claveAdmin;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (repository.count() > 0) {
            return;
        }
        repository.save(new Usuario("medico", passwordEncoder.encode(claveMedico), Rol.MEDICO));
        repository.save(new Usuario("fisio1", passwordEncoder.encode(claveFisio1), Rol.FISIO1));
        repository.save(new Usuario("fisio2", passwordEncoder.encode(claveFisio2), Rol.FISIO2));
        repository.save(new Usuario("admin", passwordEncoder.encode(claveAdmin), Rol.ADMIN));
        log.info("Usuarios iniciales creados: medico, fisio1, fisio2 y admin");
    }
}
