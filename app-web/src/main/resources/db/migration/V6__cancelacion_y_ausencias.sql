-- V6 (mejora 10): el paciente puede cancelar la cita (CANCELADA) y fisio1 registrar que no acudió (NO_ACUDIO).
-- Añadir valores a un enum persistido obliga a recrear su restricción CHECK.
alter table email_envio drop constraint if exists email_envio_estado_respuesta_check;
alter table email_envio add constraint email_envio_estado_respuesta_check
    check (estado_respuesta in ('PENDIENTE_RESPUESTA', 'CONFIRMADO', 'SOLICITA_NUEVA_CITA', 'CANCELADA', 'NO_ACUDIO'));
