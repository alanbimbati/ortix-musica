package com.mardous.booming.data.local.room

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity
class QueueEntity(
    val id: String,
    // Ortix Musica: la chiave è la posizione, non il brano, altrimenti un file presente due volte si perde al riavvio.
    @PrimaryKey
    val order: Int
)