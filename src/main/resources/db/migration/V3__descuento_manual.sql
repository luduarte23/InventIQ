-- V3: recordar si el descuento de un lote lo decidió el administrador (B13, US-04 esc. 2).
-- Sin esta columna, la revisión diaria pisaría el descuento manual y volvería a crear cada día la
-- alerta de un lote al que el administrador decidió no ponerle descuento.
-- Los lotes que ya existen quedan en automático.
ALTER TABLE batches ADD COLUMN manual_discount BOOLEAN DEFAULT FALSE NOT NULL;
