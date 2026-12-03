/*
 * Envío único en los formularios marcados con data-envio-unico (publicación del entrenamiento).
 * Decisiones de los seguimientos:
 *  - Seguimiento fisio: «Es necesario cambiar la prescripción» se oculta si se marca «Requiere seguimiento médico».
 *  - Seguimiento médico: «Es necesario cambiar la prescripción» solo es visible si el paciente continúa.
 * Elementos: [data-controla="nombreCasilla"] y data-mostrar-si="marcada|desmarcada".
 */
(function () {
    'use strict';

    function actualizar(bloque) {
        var casilla = document.querySelector('input[type="checkbox"][name="' + bloque.dataset.controla + '"]');
        if (!casilla) {
            return;
        }
        var visible = bloque.dataset.mostrarSi === 'marcada' ? casilla.checked : !casilla.checked;
        bloque.hidden = !visible;
        if (!visible) {
            bloque.querySelectorAll('input[type="checkbox"]').forEach(function (c) { c.checked = false; });
        }
    }

    // Formularios con efectos externos (publicación): un solo envío aunque se haga doble clic
    document.querySelectorAll('form[data-envio-unico]').forEach(function (formulario) {
        formulario.addEventListener('submit', function () {
            formulario.querySelectorAll('button[type="submit"]').forEach(function (boton) { boton.disabled = true; });
        });
    });

    document.querySelectorAll('[data-controla]').forEach(function (bloque) {
        var casilla = document.querySelector('input[type="checkbox"][name="' + bloque.dataset.controla + '"]');
        if (casilla) {
            casilla.addEventListener('change', function () { actualizar(bloque); });
        }
        actualizar(bloque);
    });
})();
