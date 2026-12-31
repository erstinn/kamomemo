package io.github.erstinn.kamomemo.data

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room

private val Context.settingsStore by preferencesDataStore("settings")

fun SettingsStore(context: Context) = SettingsStore(context.settingsStore)

fun openDatabase(context: Context): KamoDatabase =
    Room.databaseBuilder(context, KamoDatabase::class.java, "kamomemo.db").build()
