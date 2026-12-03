package es.prescripcionejercicio.service;

import java.util.List;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.entity.Usuario;
import es.prescripcionejercicio.repository.UsuarioRepository;

/** Usuarios persistentes en PostgreSQL: autenticación y administración básica. */
@Service
public class UsuarioService implements UserDetailsService {

    public static final int LONGITUD_MINIMA_CLAVE = 8;

    private final UsuarioRepository repository;
    private final PasswordEncoder passwordEncoder;

    public UsuarioService(UsuarioRepository repository, PasswordEncoder passwordEncoder) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) {
        Usuario usuario = repository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("Usuario no encontrado"));
        return User.withUsername(usuario.getUsername())
                .password(usuario.getPassword())
                .roles(usuario.getRol().name())
                .disabled(!usuario.isActivo())
                .build();
    }

    @Transactional(readOnly = true)
    public List<Usuario> listar() {
        return repository.findAllByOrderByUsernameAsc();
    }

    /** Activa o desactiva un usuario; nadie puede desactivarse a sí mismo (evita quedarse sin administrador). */
    @Transactional
    public Usuario cambiarActivo(Long id, boolean activo, String solicitante) {
        Usuario usuario = buscar(id);
        if (!activo && usuario.getUsername().equals(solicitante)) {
            throw new IllegalArgumentException("No puedes desactivar tu propio usuario.");
        }
        usuario.setActivo(activo);
        return usuario;
    }

    @Transactional
    public Usuario cambiarClave(Long id, String nuevaClave) {
        if (nuevaClave == null || nuevaClave.length() < LONGITUD_MINIMA_CLAVE) {
            throw new IllegalArgumentException(
                    "La contraseña debe tener al menos " + LONGITUD_MINIMA_CLAVE + " caracteres.");
        }
        Usuario usuario = buscar(id);
        usuario.setPassword(passwordEncoder.encode(nuevaClave));
        return usuario;
    }

    private Usuario buscar(Long id) {
        return repository.findById(id).orElseThrow(() -> new IllegalArgumentException("El usuario no existe."));
    }
}
