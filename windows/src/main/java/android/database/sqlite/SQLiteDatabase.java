package android.database.sqlite;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import androidx.sqlite.SQLiteConnection;
import androidx.sqlite.SQLiteStatement;
import androidx.sqlite.driver.bundled.BundledSQLiteDriver;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** SQLiteDatabase Android sur le SQLite embarqué d'androidx (le même moteur que Room). */
public final class SQLiteDatabase implements java.io.Closeable {
    public static final int CONFLICT_NONE = 0, CONFLICT_ROLLBACK = 1, CONFLICT_ABORT = 2, CONFLICT_FAIL = 3, CONFLICT_IGNORE = 4, CONFLICT_REPLACE = 5;
    public static final int OPEN_READWRITE = 0, OPEN_READONLY = 1, CREATE_IF_NECESSARY = 0x10000000;
    private static final String[] CONFLICT_VALUES = { "", " OR ROLLBACK ", " OR ABORT ", " OR FAIL ", " OR IGNORE ", " OR REPLACE " };
    private final SQLiteConnection connection;
    private final String path;
    private int transactionDepth;
    private boolean transactionSuccessful;
    private boolean open = true;

    private SQLiteDatabase(String path) {
        File f = new File(path);
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        this.path = path;
        this.connection = new BundledSQLiteDriver().open(path);
        execSQL("PRAGMA journal_mode=WAL");
        execSQL("PRAGMA foreign_keys=ON");
    }
    public static SQLiteDatabase openOrCreateDatabase(String path, Object factory) { return new SQLiteDatabase(path); }
    public static SQLiteDatabase openOrCreateDatabase(File file, Object factory) { return new SQLiteDatabase(file.getPath()); }
    public static SQLiteDatabase openDatabase(String path, Object factory, int flags) { return new SQLiteDatabase(path); }
    public static boolean deleteDatabase(File file) { boolean ok = file.delete(); new File(file.getPath() + "-wal").delete(); new File(file.getPath() + "-shm").delete(); new File(file.getPath() + "-journal").delete(); return ok; }

    public String getPath() { return path; }
    public boolean isOpen() { return open; }
    public boolean isReadOnly() { return false; }
    @Override public synchronized void close() { if (open) { open = false; connection.close(); } }

    private static void bind(SQLiteStatement st, Object[] args) {
        if (args == null) return;
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            int index = i + 1;
            if (a == null) st.bindNull(index);
            else if (a instanceof byte[]) st.bindBlob(index, (byte[]) a);
            else if (a instanceof Double || a instanceof Float) st.bindDouble(index, ((Number) a).doubleValue());
            else if (a instanceof Number) st.bindLong(index, ((Number) a).longValue());
            else if (a instanceof Boolean) st.bindLong(index, ((Boolean) a) ? 1 : 0);
            else st.bindText(index, a.toString());
        }
    }
    public synchronized void execSQL(String sql) { execSQL(sql, null); }
    public synchronized void execSQL(String sql, Object[] bindArgs) {
        try (SQLiteStatement st = connection.prepare(sql)) { bind(st, bindArgs); while (st.step()) { } }
        catch (RuntimeException e) { throw new SQLiteException(e.getMessage(), e); }
    }
    public synchronized Cursor rawQuery(String sql, String[] selectionArgs) {
        try (SQLiteStatement st = connection.prepare(sql)) {
            bind(st, selectionArgs);
            int count = st.getColumnCount();
            String[] names = new String[count];
            for (int i = 0; i < count; i++) names[i] = st.getColumnName(i);
            MatrixCursor cursor = new MatrixCursor(names);
            while (st.step()) {
                Object[] row = new Object[count];
                for (int i = 0; i < count; i++) {
                    if (st.isNull(i)) continue;
                    switch (st.getColumnType(i)) {
                        case 1: row[i] = st.getLong(i); break;
                        case 2: row[i] = st.getDouble(i); break;
                        case 4: row[i] = st.getBlob(i); break;
                        default: row[i] = st.getText(i);
                    }
                }
                cursor.addRow(row);
            }
            return cursor;
        } catch (RuntimeException e) { throw new SQLiteException(e.getMessage(), e); }
    }
    public Cursor query(String table, String[] columns, String selection, String[] selectionArgs, String groupBy, String having, String orderBy) {
        return query(table, columns, selection, selectionArgs, groupBy, having, orderBy, null);
    }
    public Cursor query(String table, String[] columns, String selection, String[] selectionArgs, String groupBy, String having, String orderBy, String limit) {
        StringBuilder sql = new StringBuilder("SELECT ");
        sql.append(columns == null || columns.length == 0 ? "*" : String.join(", ", columns)).append(" FROM ").append(table);
        if (selection != null && !selection.isEmpty()) sql.append(" WHERE ").append(selection);
        if (groupBy != null && !groupBy.isEmpty()) sql.append(" GROUP BY ").append(groupBy);
        if (having != null && !having.isEmpty()) sql.append(" HAVING ").append(having);
        if (orderBy != null && !orderBy.isEmpty()) sql.append(" ORDER BY ").append(orderBy);
        if (limit != null && !limit.isEmpty()) sql.append(" LIMIT ").append(limit);
        return rawQuery(sql.toString(), selectionArgs);
    }
    private synchronized long changesOrRowId(boolean rowId) {
        try (SQLiteStatement st = connection.prepare(rowId ? "SELECT last_insert_rowid()" : "SELECT changes()")) { return st.step() ? st.getLong(0) : 0; }
    }
    public long insert(String table, String nullColumnHack, ContentValues values) { return insertWithOnConflict(table, nullColumnHack, values, CONFLICT_NONE); }
    public long insertOrThrow(String table, String nullColumnHack, ContentValues values) { return insertWithOnConflict(table, nullColumnHack, values, CONFLICT_NONE); }
    public long replace(String table, String nullColumnHack, ContentValues values) { return insertWithOnConflict(table, nullColumnHack, values, CONFLICT_REPLACE); }
    public synchronized long insertWithOnConflict(String table, String nullColumnHack, ContentValues values, int conflictAlgorithm) {
        List<String> keys = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        for (Map.Entry<String, Object> e : values.valueSet()) { keys.add(e.getKey()); args.add(e.getValue()); }
        StringBuilder sql = new StringBuilder("INSERT").append(CONFLICT_VALUES[conflictAlgorithm]).append(" INTO ").append(table).append('(');
        if (keys.isEmpty()) sql.append(nullColumnHack).append(") VALUES (NULL)");
        else {
            sql.append(String.join(",", keys)).append(") VALUES (");
            for (int i = 0; i < keys.size(); i++) sql.append(i == 0 ? "?" : ",?");
            sql.append(')');
        }
        try { execSQL(sql.toString(), args.toArray()); return changesOrRowId(true); }
        catch (SQLiteException e) { if (conflictAlgorithm == CONFLICT_NONE) return -1; throw e; }
    }
    public synchronized int update(String table, ContentValues values, String whereClause, String[] whereArgs) { return updateWithOnConflict(table, values, whereClause, whereArgs, CONFLICT_NONE); }
    public synchronized int updateWithOnConflict(String table, ContentValues values, String whereClause, String[] whereArgs, int conflictAlgorithm) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("UPDATE").append(CONFLICT_VALUES[conflictAlgorithm]).append(' ').append(table).append(" SET ");
        int i = 0;
        for (Map.Entry<String, Object> e : values.valueSet()) { sql.append(i++ > 0 ? "," : "").append(e.getKey()).append("=?"); args.add(e.getValue()); }
        if (whereClause != null && !whereClause.isEmpty()) sql.append(" WHERE ").append(whereClause);
        if (whereArgs != null) for (String a : whereArgs) args.add(a);
        execSQL(sql.toString(), args.toArray());
        return (int) changesOrRowId(false);
    }
    public synchronized int delete(String table, String whereClause, String[] whereArgs) {
        execSQL("DELETE FROM " + table + (whereClause != null && !whereClause.isEmpty() ? " WHERE " + whereClause : ""), whereArgs);
        return (int) changesOrRowId(false);
    }
    public synchronized void beginTransaction() { if (transactionDepth++ == 0) { transactionSuccessful = false; execSQL("BEGIN IMMEDIATE"); } }
    public void beginTransactionNonExclusive() { beginTransaction(); }
    public synchronized void setTransactionSuccessful() { transactionSuccessful = true; }
    public synchronized void endTransaction() { if (--transactionDepth == 0) execSQL(transactionSuccessful ? "COMMIT" : "ROLLBACK"); }
    public synchronized boolean inTransaction() { return transactionDepth > 0; }
    public synchronized int getVersion() { try (SQLiteStatement st = connection.prepare("PRAGMA user_version")) { return st.step() ? (int) st.getLong(0) : 0; } }
    public synchronized void setVersion(int version) { execSQL("PRAGMA user_version = " + version); }
    public boolean enableWriteAheadLogging() { return true; }
    public void setForeignKeyConstraintsEnabled(boolean enable) { execSQL("PRAGMA foreign_keys=" + (enable ? "ON" : "OFF")); }
}
