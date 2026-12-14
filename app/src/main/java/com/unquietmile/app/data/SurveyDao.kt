package com.unquietmile.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SurveyDao {
    @Query("SELECT * FROM locations ORDER BY createdAt DESC")
    fun observeLocations(): Flow<List<SurveyLocation>>

    @Query("SELECT * FROM locations WHERE id = :id")
    fun observeLocation(id: String): Flow<SurveyLocation?>

    @Query("SELECT * FROM locations WHERE id = :id")
    suspend fun getLocation(id: String): SurveyLocation?

    @Query("SELECT * FROM locations ORDER BY createdAt")
    suspend fun allLocations(): List<SurveyLocation>

    @Upsert
    suspend fun upsertLocation(location: SurveyLocation)

    @Query("DELETE FROM locations WHERE id = :id")
    suspend fun deleteLocation(id: String)

    @Query("SELECT * FROM photos WHERE locationId = :locationId ORDER BY takenAt")
    fun observePhotos(locationId: String): Flow<List<SurveyPhoto>>

    @Query("SELECT * FROM photos ORDER BY takenAt")
    fun observeAllPhotos(): Flow<List<SurveyPhoto>>

    @Query("SELECT * FROM photos WHERE locationId = :locationId ORDER BY takenAt")
    suspend fun photosFor(locationId: String): List<SurveyPhoto>

    @Query("SELECT * FROM photos WHERE id = :id")
    fun observePhoto(id: String): Flow<SurveyPhoto?>

    @Query("SELECT * FROM photos WHERE id = :id")
    suspend fun getPhoto(id: String): SurveyPhoto?

    @Upsert
    suspend fun upsertPhoto(photo: SurveyPhoto)

    @Delete
    suspend fun deletePhoto(photo: SurveyPhoto)

    @Query("SELECT * FROM voice_notes WHERE locationId = :locationId ORDER BY recordedAt")
    fun observeVoiceNotes(locationId: String): Flow<List<VoiceNote>>

    @Query("SELECT * FROM voice_notes WHERE locationId = :locationId ORDER BY recordedAt")
    suspend fun voiceNotesFor(locationId: String): List<VoiceNote>

    @Query("SELECT * FROM voice_notes WHERE id = :id")
    suspend fun getVoiceNote(id: String): VoiceNote?

    @Upsert
    suspend fun upsertVoiceNote(note: VoiceNote)

    @Delete
    suspend fun deleteVoiceNote(note: VoiceNote)
}
