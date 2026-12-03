-- V5 (mejora 9): recordatorios de cita enviados por el temporizador del proceso (null = ninguno).
alter table email_envio add column if not exists recordatorios integer;
