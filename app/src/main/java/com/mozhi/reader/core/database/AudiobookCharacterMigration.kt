package com.mozhi.reader.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal object AudiobookCharacterMigration : Migration(43, 44) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE audiobook_roles ADD COLUMN characterKey TEXT")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_audiobook_roles_bookId_characterKey ON audiobook_roles(bookId, characterKey)")
    }
}
