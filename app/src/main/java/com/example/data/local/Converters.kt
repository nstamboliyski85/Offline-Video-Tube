package com.example.data.local

import androidx.room.TypeConverter
import com.example.data.model.DownloadMediaType
import com.example.data.model.DownloadStatus
import com.example.data.model.ExtractionStatus

class Converters {
    @TypeConverter
    fun fromDownloadStatus(value: DownloadStatus): String = value.name

    @TypeConverter
    fun toDownloadStatus(value: String): DownloadStatus =
        runCatching { DownloadStatus.valueOf(value) }.getOrDefault(DownloadStatus.NONE)

    @TypeConverter
    fun fromDownloadMediaType(value: DownloadMediaType): String = value.name

    @TypeConverter
    fun toDownloadMediaType(value: String): DownloadMediaType =
        runCatching { DownloadMediaType.valueOf(value) }.getOrDefault(DownloadMediaType.VIDEO)

    @TypeConverter
    fun fromExtractionStatus(value: ExtractionStatus): String = value.name

    @TypeConverter
    fun toExtractionStatus(value: String): ExtractionStatus =
        runCatching { ExtractionStatus.valueOf(value) }.getOrDefault(ExtractionStatus.NONE)
}
