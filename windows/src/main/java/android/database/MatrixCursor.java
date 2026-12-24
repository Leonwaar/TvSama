package android.database;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Curseur en mémoire ; sert aussi de résultat matérialisé aux requêtes SQLite du bureau. */
public class MatrixCursor implements Cursor {
    private final String[] columns;
    private final List<Object[]> rows = new ArrayList<>();
    private int position = -1;
    private boolean closed;

    public MatrixCursor(String[] columnNames) { this.columns = columnNames; }
    public MatrixCursor(String[] columnNames, int initialCapacity) { this(columnNames); }
    public void addRow(Object[] columnValues) { rows.add(Arrays.copyOf(columnValues, columns.length)); }
    public void addRow(Iterable<?> columnValues) { List<Object> l = new ArrayList<>(); for (Object o : columnValues) l.add(o); addRow(l.toArray()); }

    private Object value(int column) {
        if (position < 0 || position >= rows.size()) throw new IndexOutOfBoundsException("Index " + position + " requested, with a size of " + rows.size());
        return rows.get(position)[column];
    }
    @Override public int getCount() { return rows.size(); }
    @Override public int getPosition() { return position; }
    @Override public boolean move(int offset) { return moveToPosition(position + offset); }
    @Override public boolean moveToPosition(int p) {
        if (p >= rows.size()) { position = rows.size(); return false; }
        if (p < 0) { position = -1; return false; }
        position = p; return true;
    }
    @Override public boolean moveToFirst() { return moveToPosition(0); }
    @Override public boolean moveToLast() { return moveToPosition(rows.size() - 1); }
    @Override public boolean moveToNext() { return moveToPosition(position + 1); }
    @Override public boolean moveToPrevious() { return moveToPosition(position - 1); }
    @Override public boolean isFirst() { return position == 0 && !rows.isEmpty(); }
    @Override public boolean isLast() { return !rows.isEmpty() && position == rows.size() - 1; }
    @Override public boolean isBeforeFirst() { return rows.isEmpty() || position == -1; }
    @Override public boolean isAfterLast() { return rows.isEmpty() || position == rows.size(); }
    @Override public int getColumnIndex(String name) {
        for (int i = 0; i < columns.length; i++) if (columns[i].equalsIgnoreCase(name)) return i;
        int dot = name.lastIndexOf('.');
        if (dot >= 0) return getColumnIndex(name.substring(dot + 1));
        return -1;
    }
    @Override public int getColumnIndexOrThrow(String name) {
        int i = getColumnIndex(name);
        if (i < 0) throw new IllegalArgumentException("column '" + name + "' does not exist. Available columns: " + Arrays.toString(columns));
        return i;
    }
    @Override public String getColumnName(int i) { return columns[i]; }
    @Override public String[] getColumnNames() { return columns.clone(); }
    @Override public int getColumnCount() { return columns.length; }
    @Override public byte[] getBlob(int i) { Object v = value(i); return v instanceof byte[] ? (byte[]) v : v == null ? null : v.toString().getBytes(); }
    @Override public String getString(int i) { Object v = value(i); if (v == null) return null; if (v instanceof byte[]) return new String((byte[]) v); if (v instanceof Double || v instanceof Float) { double d = ((Number) v).doubleValue(); if (d == Math.rint(d) && !Double.isInfinite(d)) return String.valueOf(d); } return v.toString(); }
    private Number number(int i) { Object v = value(i); if (v == null) return 0; if (v instanceof Number) return (Number) v; if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0; try { return Double.parseDouble(v.toString()); } catch (NumberFormatException e) { return 0; } }
    @Override public short getShort(int i) { return number(i).shortValue(); }
    @Override public int getInt(int i) { return number(i).intValue(); }
    @Override public long getLong(int i) { return number(i).longValue(); }
    @Override public float getFloat(int i) { return number(i).floatValue(); }
    @Override public double getDouble(int i) { return number(i).doubleValue(); }
    @Override public int getType(int i) { Object v = value(i); if (v == null) return FIELD_TYPE_NULL; if (v instanceof byte[]) return FIELD_TYPE_BLOB; if (v instanceof Double || v instanceof Float) return FIELD_TYPE_FLOAT; if (v instanceof Number) return FIELD_TYPE_INTEGER; return FIELD_TYPE_STRING; }
    @Override public boolean isNull(int i) { return value(i) == null; }
    @Override public void close() { closed = true; }
    @Override public boolean isClosed() { return closed; }
}
