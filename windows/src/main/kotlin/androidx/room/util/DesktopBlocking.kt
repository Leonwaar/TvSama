@file:JvmName("DesktopRoomBlocking")
package androidx.room.util

import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteConnection
import kotlinx.coroutines.runBlocking

/**
 * Room JVM n'accepte que des DAO suspendus ; les DAO de StreamFlix ont aussi des fonctions
 * bloquantes (comme Room Android). Même contrat qu'Android : exécution sur le fil appelant.
 */
fun <R> performBlocking(
    db: RoomDatabase,
    isReadOnly: Boolean,
    inTransaction: Boolean,
    block: (SQLiteConnection) -> R,
): R = runBlocking { performSuspending(db, isReadOnly, inTransaction, block) }
