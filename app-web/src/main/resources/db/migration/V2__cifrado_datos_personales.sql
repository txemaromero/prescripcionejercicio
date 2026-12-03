-- V2: los datos personales de las notificaciones se guardan cifrados (el valor cifrado ocupa más que el original,
-- por eso pasan a text) y la huella del email permite localizar los datos de un paciente sin descifrarlos.
-- Los registros existentes los cifra la migración Java V3 (necesita la clave DATOS_CLAVE).
alter table email_envio alter column nombre_paciente set data type text;
alter table email_envio alter column apellidos_paciente set data type text;
alter table email_envio alter column email_destino set data type text;
alter table email_envio alter column observaciones_cita set data type text;
alter table email_envio add column if not exists email_hash varchar(64);
create index if not exists idx_email_envio_email_hash on email_envio (email_hash);
