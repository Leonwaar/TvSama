package android.database.sqlite;

import android.content.Context;

public abstract class SQLiteOpenHelper implements AutoCloseable {
    private final Context context;
    private final String name;
    private final int version;
    private SQLiteDatabase database;

    public SQLiteOpenHelper(Context context, String name, Object factory, int version) {
        this.context = context; this.name = name; this.version = version;
    }
    public String getDatabaseName() { return name; }
    public SQLiteDatabase getWritableDatabase() { return open(); }
    public SQLiteDatabase getReadableDatabase() { return open(); }
    private synchronized SQLiteDatabase open() {
        if (database != null && database.isOpen()) return database;
        String path = name == null ? ":memory:" : context.getDatabasePath(name).getPath();
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(path, null);
        onConfigure(db);
        int current = db.getVersion();
        if (current != version) {
            db.beginTransaction();
            try {
                if (current == 0) onCreate(db);
                else if (current > version) onDowngrade(db, current, version);
                else onUpgrade(db, current, version);
                db.setVersion(version);
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
        onOpen(db);
        database = db;
        return db;
    }
    public void onConfigure(SQLiteDatabase db) {}
    public abstract void onCreate(SQLiteDatabase db);
    public abstract void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion);
    public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) { throw new SQLiteException("Can't downgrade database from version " + oldVersion + " to " + newVersion); }
    public void onOpen(SQLiteDatabase db) {}
    public void setWriteAheadLoggingEnabled(boolean enabled) {}
    @Override public synchronized void close() { if (database != null) { database.close(); database = null; } }
}
