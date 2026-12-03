-- V4: registro de accesos por paciente. Cada evento de auditoría sobre los datos de un paciente guarda la instancia
-- de su proceso, para saber quién ha accedido a ellos (y mostrarlo en /admin/privacidad). Los eventos anteriores
-- quedan sin instancia.
alter table evento_auditoria add column if not exists process_instance_id bigint;
create index if not exists idx_auditoria_proceso on evento_auditoria (process_instance_id);
