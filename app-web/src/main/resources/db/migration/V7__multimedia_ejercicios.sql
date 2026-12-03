-- V7 (mejora 12): imagen y vídeo de cada ejercicio del catálogo. La imagen va en su propia tabla para no cargarla
-- con el catálogo; ejercicio guarda su tipo (null = sin imagen), una versión (la URL cambia con cada imagen nueva y el
-- navegador no usa una copia antigua) y el enlace del vídeo.
alter table ejercicio add column if not exists imagen_tipo varchar(30);
alter table ejercicio add column if not exists imagen_version integer;
alter table ejercicio add column if not exists video_url varchar(500);
create table if not exists ejercicio_imagen (
    ejercicio_id bigint not null,
    contenido bytea not null,
    constraint ejercicio_imagen_pkey primary key (ejercicio_id)
);
alter table ejercicio_imagen drop constraint if exists ejercicio_imagen_ejercicio_fk;
alter table ejercicio_imagen add constraint ejercicio_imagen_ejercicio_fk
    foreign key (ejercicio_id) references ejercicio (id);
