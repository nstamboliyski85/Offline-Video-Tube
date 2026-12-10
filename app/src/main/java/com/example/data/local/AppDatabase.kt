package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.FolderEntity
import com.example.data.model.FolderMediaCrossRef
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistEntity
import com.example.data.model.PlaylistMediaCrossRef

@Database(
    entities = [
        MediaItemEntity::class,
        FolderEntity::class,
        PlaylistEntity::class,
        PlaylistMediaCrossRef::class,
        FolderMediaCrossRef::class
    ],
    version = 4,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN embedUrl TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN platformName TEXT NOT NULL DEFAULT 'YouTube'")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `folders` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `iconKey` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `folder_media_cross_ref` (
                        `folderId` INTEGER NOT NULL,
                        `mediaId` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`folderId`, `mediaId`),
                        FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`mediaId`) REFERENCES `media_items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_folder_media_cross_ref_folderId` ON `folder_media_cross_ref` (`folderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_folder_media_cross_ref_mediaId` ON `folder_media_cross_ref` (`mediaId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playlists_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `folderId` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `playlists_new` (`id`, `name`, `description`, `folderId`, `createdAt`)
                    SELECT `id`, `name`, `description`, NULL, `createdAt` FROM `playlists`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `playlists`")
                db.execSQL("ALTER TABLE `playlists_new` RENAME TO `playlists`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlists_folderId` ON `playlists` (`folderId`)")

                db.execSQL("ALTER TABLE `playlist_media_cross_ref` ADD COLUMN `sortOrder` INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `savedLocationLabel` TEXT")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "offline_youtube.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
