/* Botón «Rellenar datos de prueba»: completa el formulario con datos ficticios y clínicamente neutros. */
(function () {
    'use strict';

    var CONJUNTOS = {
        evaluacionMedica: {
            nombre: 'Lucía',
            apellidos: 'Martínez García',
            edad: 45,
            email: 'paciente@example.com',
            patologias: 'Dolor lumbar recurrente',
            peso: 72.5,
            altura: 168,
            tensionArterial: '120/80',
            frecuenciaCardiacaReposo: 68,
            medicacionActual: 'Sin medicación habitual',
            nivelActividad: 'MODERADO',
            riesgoCardiovascular: 'BAJO',
            dolorActual: 4,
            zonaDolor: 'Zona lumbar',
            contraindicaciones: 'Evitar cargas elevadas sobre la columna en la fase inicial',
            objetivoPrincipal: 'FUERZA',
            necesitaRevisionFisio: true,
            fechaCitaFisio: dentroDeUnaSemana
        },
        evaluacionFisica: {
            dolorEscala: 4,
            limitacionFuncional: 'Molestia al flexionar el tronco y al permanecer sentada durante periodos largos',
            rangoMovimiento: 'Flexión lumbar ligeramente limitada; resto de rangos conservados',
            observacionesPostura: 'Ligera hiperlordosis lumbar en bipedestación',
            nivelMovilidad: 'MEDIO',
            equilibrio: 'MEDIO',
            fuerzaGeneral: 'BAJO',
            recomendacionesFisio: 'Trabajo progresivo de movilidad y fortalecimiento de la musculatura estabilizadora',
            comentarioFisioterapeuta: 'Paciente colaboradora y motivada para iniciar el programa'
        },
        prescripcionFisica: {
            duracionSemanas: 8,
            frecuenciaSemanal: 3,
            objetivoPrincipal: 'Mejorar la movilidad lumbar y ganar fuerza en la musculatura estabilizadora',
            tipoTrabajo: 'Movilidad, fuerza básica y trabajo cardiovascular suave',
            restricciones: 'Sin impactos ni cargas elevadas',
            observaciones: 'Revisar la tolerancia al ejercicio a las 4 semanas'
        },
        entrenamiento: {
            nombrePlan: 'Plan inicial de movilidad y fuerza lumbar',
            indicacionesGenerales: 'Calentar 5 minutos con caminata suave. Realizar los ejercicios sin dolor '
                + 'y descansar 60 segundos entre series.',
            observacionesEntrenador: 'Aumentar las repeticiones de forma progresiva según la tolerancia.',
            ejercicios: ['Movilidad de cadera', 'Puente de glúteo', 'Caminata suave']
        },
        seguimientoFisio: {
            dolorActual: 2,
            adherencia: 85,
            evolucion: 'Mejora de la movilidad y disminución del dolor lumbar',
            incidencias: 'Ninguna',
            observaciones: 'Mantener el plan actual',
            requiereSeguimientoMedico: false,
            cambiaPrescripcion: false
        },
        reprogramacionCita: {
            fechaCita: dentroDeUnaSemana,
            observaciones: 'Acudir con ropa cómoda; la revisión dura unos 45 minutos'
        },
        seguimientoMedico: {
            evolucionClinica: 'Evolución favorable, sin eventos adversos',
            nuevasContraindicaciones: 'Ninguna',
            observaciones: 'Continuar con el programa de ejercicio',
            necesitaContinuar: true,
            cambiaPrescripcion: false
        }
    };

    /** Valor de un campo datetime-local: dentro de 7 días a las 10:00 (hora local). */
    function dentroDeUnaSemana() {
        var fecha = new Date();
        fecha.setDate(fecha.getDate() + 7);
        var dos = function (n) { return (n < 10 ? '0' : '') + n; };
        return fecha.getFullYear() + '-' + dos(fecha.getMonth() + 1) + '-' + dos(fecha.getDate()) + 'T10:00';
    }

    function rellenar(formulario, datos) {
        Object.keys(datos).forEach(function (campo) {
            if (campo === 'ejercicios') {
                formulario.querySelectorAll('input[name="ejercicioIds"]').forEach(function (casilla) {
                    casilla.checked = datos.ejercicios.indexOf(casilla.dataset.nombre) >= 0;
                });
                return;
            }
            formulario.querySelectorAll('[name="' + campo + '"]').forEach(function (elemento) {
                if (elemento.type === 'checkbox') {
                    elemento.checked = Boolean(datos[campo]);
                } else {
                    elemento.value = typeof datos[campo] === 'function' ? datos[campo]() : datos[campo];
                }
                elemento.dispatchEvent(new Event('change', { bubbles: true }));
            });
        });
    }

    document.querySelectorAll('[data-datos-prueba]').forEach(function (boton) {
        boton.addEventListener('click', function () {
            var formulario = document.getElementById('formulario');
            var datos = CONJUNTOS[boton.dataset.datosPrueba];
            if (formulario && datos) {
                rellenar(formulario, datos);
            }
        });
    });
})();
