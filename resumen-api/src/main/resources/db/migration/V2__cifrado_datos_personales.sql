-- V2: los datos del paciente y del plan se guardan cifrados (el valor cifrado ocupa más que el original, por eso
-- pasan a text) y la huella del email permite localizar los resúmenes de un paciente sin descifrarlos.
-- Los resúmenes existentes los cifra la migración Java V3 (necesita la clave DATOS_CLAVE).
alter table resumen_entrenamiento alter column nombre_paciente set data type text;
alter table resumen_entrenamiento alter column apellidos_paciente set data type text;
alter table resumen_entrenamiento alter column email_paciente set data type text;
alter table resumen_entrenamiento alter column nombre_plan set data type text;
alter table resumen_entrenamiento add column if not exists email_hash varchar(64);
create index if not exists idx_resumen_email_hash on resumen_entrenamiento (email_hash);
