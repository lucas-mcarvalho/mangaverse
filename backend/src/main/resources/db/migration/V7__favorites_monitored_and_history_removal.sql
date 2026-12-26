-- Favoritar passa a ligar o monitoramento de capítulos novos: sem isso os favoritos nunca geravam aviso.
UPDATE library_entries SET monitored = TRUE WHERE favorite;

-- "Remover do histórico": leituras até este momento deixam de aparecer em "Continuar lendo" (os lidos continuam marcados).
ALTER TABLE library_entries ADD COLUMN history_cleared_at TIMESTAMPTZ;
