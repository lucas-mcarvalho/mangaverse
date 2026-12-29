package com.mangaverse.desktop.db;

import java.io.Closeable;
import java.util.List;

/**
 * Resultado de uma consulta, já lido para a memória. Em Java, como o do Android: para o Kotlin, getString() pode ou não
 * ser nulo, e o Db.kt do celular compila sem mudança.
 */
public final class Cursor implements Closeable {
    private final List<String> columns;
    private final List<Object[]> rows;
    private int row = -1;

    public Cursor(List<String> columns, List<Object[]> rows) {
        this.columns = columns;
        this.rows = rows;
    }

    public int getCount() { return rows.size(); }

    public boolean moveToNext() {
        if (row < rows.size()) row++;
        return row < rows.size();
    }

    public boolean moveToFirst() {
        row = 0;
        return !rows.isEmpty();
    }

    public int getColumnIndexOrThrow(String name) {
        for (int i = 0; i < columns.size(); i++) if (columns.get(i).equalsIgnoreCase(name)) return i;
        throw new IllegalArgumentException("coluna '" + name + "' não existe");
    }

    private Object at(int i) { return rows.get(row)[i]; }

    public boolean isNull(int i) { return at(i) == null; }

    public String getString(int i) {
        Object v = at(i);
        return v == null ? null : v.toString();
    }

    public long getLong(int i) {
        Object v = at(i);
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return v == null ? 0 : Long.parseLong(v.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public int getInt(int i) { return (int) getLong(i); }

    public double getDouble(int i) {
        Object v = at(i);
        if (v instanceof Number) return ((Number) v).doubleValue();
        try {
            return v == null ? 0 : Double.parseDouble(v.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public float getFloat(int i) { return (float) getDouble(i); }

    @Override
    public void close() { }
}
