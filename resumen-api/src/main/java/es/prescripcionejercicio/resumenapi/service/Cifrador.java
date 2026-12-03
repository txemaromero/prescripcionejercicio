package es.prescripcionejercicio.resumenapi.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Cifrado en reposo de los datos personales (AES-256-GCM, IV aleatorio por valor) y huella para buscar por email
 * sin descifrar (HMAC-SHA256 con una clave derivada distinta). La clave sale de DATOS_CLAVE (32 bytes en Base64).
 * Los valores cifrados empiezan por «v1:»; los anteriores al cifrado se leen tal cual hasta que la migración V3
 * los cifra.
 */
@Component
public class Cifrador {

    public static final String PREFIJO = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec claveCifrado;
    private final SecretKeySpec claveHuella;
    private final SecureRandom aleatorio = new SecureRandom();

    public Cifrador(@Value("${app.datos.clave:}") String claveBase64) {
        byte[] clave;
        try {
            clave = Base64.getDecoder().decode(claveBase64.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("DATOS_CLAVE no es Base64 válido", e);
        }
        if (clave.length != 32) {
            throw new IllegalStateException("DATOS_CLAVE debe ser una clave de 32 bytes en Base64 "
                    + "(se genera con: openssl rand -base64 32)");
        }
        this.claveCifrado = new SecretKeySpec(clave, "AES");
        this.claveHuella = new SecretKeySpec(derivar(clave, "huella-email"), "HmacSHA256");
    }

    public String cifrar(String texto) {
        if (texto == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            aleatorio.nextBytes(iv);
            Cipher cifra = Cipher.getInstance("AES/GCM/NoPadding");
            cifra.init(Cipher.ENCRYPT_MODE, claveCifrado, new GCMParameterSpec(TAG_BITS, iv));
            byte[] cifrado = cifra.doFinal(texto.getBytes(StandardCharsets.UTF_8));
            return PREFIJO + Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(iv.length + cifrado.length).put(iv).put(cifrado).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar el dato", e);
        }
    }

    /** Descifra un valor «v1:»; un valor sin prefijo (anterior al cifrado) se devuelve tal cual. */
    public String descifrar(String valor) {
        if (valor == null || !valor.startsWith(PREFIJO)) {
            return valor;
        }
        try {
            byte[] datos = Base64.getDecoder().decode(valor.substring(PREFIJO.length()));
            Cipher cifra = Cipher.getInstance("AES/GCM/NoPadding");
            cifra.init(Cipher.DECRYPT_MODE, claveCifrado, new GCMParameterSpec(TAG_BITS, datos, 0, IV_BYTES));
            return new String(cifra.doFinal(datos, IV_BYTES, datos.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("No se pudo descifrar el dato (¿DATOS_CLAVE distinta?)", e);
        }
    }

    /** Huella del email (sin mayúsculas ni espacios) para localizar los datos de un paciente sin descifrarlos. */
    public String huella(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(claveHuella);
            return HexFormat.of().formatHex(
                    mac.doFinal(email.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo calcular la huella del email", e);
        }
    }

    private static byte[] derivar(byte[] clave, String uso) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(clave);
            return sha.digest(uso.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
